# Keep JNI bridge class and native method names intact for Rust libsplitwise_core.so
-keep class com.splitwiseclone.bridge.NativeBridge {
    public static native <methods>;
    public <methods>;
}

# Keep kotlinx.serialization annotations and generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.splitwiseclone.bridge.**$$serializer { *; }
-keepclassmembers class com.splitwiseclone.bridge.** {
    *** Companion;
}
-keepclasseswithmembers class com.splitwiseclone.bridge.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Kotlin Serialization route objects if using type-safe Navigation
-keep,includedescriptorclasses class com.splitwiseclone.ui.navigation.**$$serializer { *; }
-keepclassmembers class com.splitwiseclone.ui.navigation.** {
    *** Companion;
}
-keepclasseswithmembers class com.splitwiseclone.ui.navigation.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Biometric & WorkManager safety
-keep class androidx.work.** { *; }
-keep class androidx.biometric.** { *; }

# Sign in with Google finds this provider by name.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }

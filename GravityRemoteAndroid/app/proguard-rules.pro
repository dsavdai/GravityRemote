-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# kotlinx.serialization 官方防混淆规则
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.antigravity.remote.model.** { *; }
-keep,includedescriptorclasses class com.antigravity.remote.service.** { *; }
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class **$$serializer { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class * implements kotlinx.serialization.KSerializer {
    public static final ** INSTANCE;
}

-dontwarn okhttp3.**
-dontwarn okio.**

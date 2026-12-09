# The Anthropic SDK uses Jackson to deserialize models and build structured output schemas.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep class com.anthropic.** { *; }
-keep class com.fasterxml.jackson.** { *; }

# Jackson probes optional JavaBeans annotations. The app passes a JSON schema directly to
# Anthropic, so the SDK's JVM-only schema inference from annotated Java types is unused.
-dontwarn java.beans.ConstructorProperties
-dontwarn java.beans.Transient
-dontwarn java.lang.reflect.AnnotatedParameterizedType
-dontwarn java.lang.reflect.AnnotatedType

# These methods are resolved by name in the C++ libraries.
-keepclasseswithmembernames class io.github.kafeg.inkpeek.mt.** {
    native <methods>;
}

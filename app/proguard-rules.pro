# Preserve line numbers for readable release stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Required by Gson and Retrofit 2 for generic types, suspend functions, and annotations
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, Exceptions

# Official Retrofit 2 + Kotlin Coroutines rules for R8 Full Mode
# (Prevents stripping generic <T> from Continuation<T>, Call<T>, and Response<T>)
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep,allowobfuscation,allowshrinking class * extends retrofit2.CallAdapter$Factory
-keep,allowobfuscation,allowshrinking class * extends retrofit2.Converter$Factory
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1> { <methods>; }

# Official Gson rules for R8 Full Mode (TypeToken generic signatures & custom adapters/deserializers)
-keep,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep,allowobfuscation,allowshrinking class * extends com.google.gson.reflect.TypeToken
-keepclassmembers class * extends com.google.gson.reflect.TypeToken {
    <init>();
}
-keep class * implements com.google.gson.TypeAdapter
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Keep Retrofit API interfaces and all remote DTOs (TMDB, Trakt, Real-Debrid)
-keep interface com.example.peak.data.remote.api.** { *; }
-keep class com.example.peak.data.remote.api.** { *; }
-keep class com.example.peak.data.remote.dto.** { *; }

# Keep all PEAK domain models & enums serialized to SharedPreferences / parsed via Gson
# (ContinueWatchingItem, Watchlist/WatchlistItem, Addon/AddonManifest, AddonStream, Movie, BrandIdentity, MediaType, etc.)
-keep class com.example.peak.domain.model.** { *; }
-keep interface com.example.peak.domain.model.** { *; }
-keepclassmembers enum com.example.peak.domain.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    *;
}

# Local Media3 FFmpeg audio decoder AAR (loaded reflectively by DefaultRenderersFactory and invoked via JNI)
-keep class androidx.media3.decoder.ffmpeg.** { *; }

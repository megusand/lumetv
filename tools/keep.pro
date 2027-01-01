-keep class br.gus.playerm3u.** { *; }
-keep class com.google.android.gms.cast.** { *; }
-keep class com.google.android.gms.common.** { *; }
-keep class com.google.android.gms.internal.cast.** { *; }
-keep class com.google.android.gms.internal.common.** { *; }
-keep class androidx.media3.** { *; }
-keep class androidx.mediarouter.** { *; }
-keep class androidx.media.** { *; }
-keep class * extends android.app.Activity { *; }
-keep class * extends android.app.Service { *; }
-keep class * extends android.content.BroadcastReceiver { *; }
-keep class * extends android.content.ContentProvider { *; }
-keepattributes Signature,Exceptions,InnerClasses,EnclosingMethod
-dontwarn **

# v3.10: nao ofuscar (Cast/GMS/AndroidX usam reflexao e nomes em manifesto)
-dontobfuscate
-keep class com.google.android.gms.** { *; }
-keep class com.google.android.datatransport.** { *; }
-keep class com.google.firebase.** { *; }
-keep class androidx.mediarouter.** { *; }
-keep class androidx.media.** { *; }
-keep class * implements android.os.Parcelable { public static final ** CREATOR; }
-keepattributes *Annotation*,Signature,Exceptions,InnerClasses,EnclosingMethod

-keep class javax.inject.** { *; }
-keep class dagger.** { *; }
-keep interface javax.inject.** { *; }

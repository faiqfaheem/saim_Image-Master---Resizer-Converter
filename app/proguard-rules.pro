# Keep Kotlin metadata & Parcelable/Serializable models (PaperDB / Kryo / Navigation)
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class kotlin.Metadata { *; }
-keep class com.image.resizer.pixconverter.pixcompressor.app.models.** { *; }
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    !static !transient <fields>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# PaperDB & Kryo
-keep class io.paperdb.** { *; }
-keep class com.esotericsoftware.kryo.** { *; }
-dontwarn com.esotericsoftware.kryo.**
-dontwarn org.objenesis.**

# AVIF Coder JNI
-keep class com.radzivon.bartoshyk.avif.coder.** { *; }
-dontwarn com.radzivon.bartoshyk.avif.coder.**

# AndroidSVG
-keep class com.caverock.androidsvg.** { *; }

# Google Next-Gen Mobile Ads SDK & UMP
-keep class com.google.android.libraries.ads.mobile.sdk.** { *; }
-keep class com.google.android.ump.** { *; }
-keep class com.google.android.gms.ads.** { *; }

# Firebase & Crashlytics
-keepattributes SourceFile,LineNumberTable
-keep public class * extends java.lang.Exception

# WorkManager
-keep class * extends androidx.work.Worker
-keep class * extends androidx.work.CoroutineWorker
-keep class * extends androidx.work.ListenableWorker

# Custom Views inflated from XML
-keepclasseswithmembers class * {
    public <init>(android.content.Context, android.util.AttributeSet);
}
-keepclasseswithmembers class * {
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

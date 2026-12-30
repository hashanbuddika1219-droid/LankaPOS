-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class com.lankapos.app.data.local.** { *; }
-keep class com.lankapos.app.data.cloud.** { *; }
-keep class com.lankapos.app.data.CartLine { *; }

# Firebase Auth, Firestore, Play Services, Credential Manager & Google Sign-In
-keep class com.google.firebase.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-keep class androidx.credentials.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.android.gms.**
-dontwarn com.google.firebase.**
-dontwarn javax.annotation.**

# ML Kit Barcode Scanning, CameraX & ZXing
-keep class com.google.mlkit.** { *; }
-keep class androidx.camera.** { *; }
-keep class com.google.zxing.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn org.slf4j.**

# Security: strip verbose/debug/info Logcat output from release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

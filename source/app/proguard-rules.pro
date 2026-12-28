# Preserve metadata used by Android/Kotlin and runtime annotations.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep source file/line information for useful crash diagnostics without
# disabling class/member obfuscation.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Shizuku's consumer rules are supplied by its Android libraries.
# Do not add broad keep rules for the app package: R8 should obfuscate it.

# KeyCaptureService resolves Shizuku.newProcess by reflection. Keep the exact
# method name/signature in minified release builds so mouse input survives R8.
-keep class rikka.shizuku.Shizuku {
    public static java.lang.Process newProcess(java.lang.String[], java.lang.String[], java.lang.String);
}

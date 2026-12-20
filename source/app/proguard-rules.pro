# Preserve metadata used by Android/Kotlin and runtime annotations.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep source file/line information for useful crash diagnostics without
# disabling class/member obfuscation.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Shizuku's consumer rules are supplied by its Android libraries.
# Do not add broad keep rules for the app package: R8 should obfuscate it.

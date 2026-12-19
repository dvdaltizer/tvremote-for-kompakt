# Names stay as written, so a crash still reads plainly. The speed comes from R8's inlining and shrinking, not from short
# names.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

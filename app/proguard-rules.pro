# Bina OCR release rules.
#
# The LiteRT runtime and the model wrapper are only touched reflectively in a
# couple of places (the Interpreter class name shows up in error strings), and
# the INI-free Tensor class is used through its public API, so a light keep set
# is enough.

# LiteRT / TensorFlow Lite runtime.
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn org.tensorflow.lite.**

# Keep the app's model-facing classes; they are cheap and avoiding surprises
# around signature lookup is worth a few KB.
-keep class ir.bina.ocr.ocr.BinaRecognizer { *; }
-keep class ir.bina.ocr.ocr.Microscopy* { *; }

# Keep line-number information so crash reports stay useful.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

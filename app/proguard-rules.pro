# Release builds are shrunk with R8. Only code loaded by name at runtime needs a rule here; AndroidX, Compose and
# kotlinx.coroutines (its ServiceLoader lookup) ship their own. Check with tools/release_check/check.sh.

# ML Kit text recognition reaches its own internals by reflection and from native code; shrinking them breaks
# every scan in release builds.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_** { *; }

# Readable crash traces (file and line), retraced with app/build/outputs/mapping/release/mapping.txt.
-keepattributes SourceFile,LineNumberTable

# Not needed: JSON is org.json (part of Android, not shrunk) read by key, not reflection; no Gson, crypto
# libraries, Class.forName, JNI of our own, or WebView JavaScript interfaces.

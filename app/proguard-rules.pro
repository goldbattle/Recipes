# ML Kit text recognition reads its own internals reflectively; shrinking them breaks every scan in release builds.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_** { *; }

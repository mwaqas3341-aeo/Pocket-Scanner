# ---------------------------------------------------------------- ML Kit (unbundled)
# The recogniser is a Play services module loaded by name from the client library.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# ---------------------------------------------------------------- PDFBox / BouncyCastle
# pdfbox-android resolves its bundled fonts and glyph lists through its own resource loader,
# which looks classes up by name; R8 must not rename or drop any of it.
-keep class com.tom_roush.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn com.tom_roush.**
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn org.apache.**

# ---------------------------------------------------------------- Room
-keep class androidx.room.** { *; }
-keep @androidx.room.Entity class * { *; }

# ---------------------------------------------------------------- misc
# Kotlin coroutines service loader entries and enum values used by reflection.
-keepclassmembers enum * { *; }
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

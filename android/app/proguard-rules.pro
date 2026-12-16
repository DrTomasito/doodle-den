# UniFFI's Kotlin bindings reach the Rust library through JNA, which finds the bindings' native
# functions and structures by reflection: keep both.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class io.github.artcraftandroid.procraft.core.** { *; }
# the JNI functions the library exports are found by these names
-keep class io.github.artcraftandroid.procraft.canvas.NativeWindows { *; }
-dontwarn java.awt.**

# Google's document scanner (ML Kit; the kid edition's Scan a drawing) finds its parts as the app
# starts, by the names its manifest lists, and makes each with its no-argument constructor, by
# reflection. R8 took those constructors out ("Could not instantiate ...CommonComponentRegistrar"
# in the log), and asking for the scanner then failed: keep them.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# M13: Google's Nearby Connections (the kid edition's Draw together). Its own rules keep what it
# reads by reflection; its parts are kept whole as well, since a game can only be tried with two
# tablets and a part taken out (as B28 was for the scanner) would show only there.
-keep class com.google.android.gms.nearby.** { *; }

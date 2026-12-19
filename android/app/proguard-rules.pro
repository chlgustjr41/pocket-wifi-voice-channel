# The generated engine bindings are called from native code by name.
-keep class com.sun.jna.** { *; }
-keep class dev.wifivc.engine.** { *; }
-dontwarn java.awt.**

-dontobfuscate
-dontoptimize

-keep class kotlin.** { *; }

-dontwarn android.content.res.**
-dontwarn com.google.j2objc.annotations.*
-dontwarn java.awt.**
-dontwarn javax.**
-dontwarn org.slf4j.**
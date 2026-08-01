# Keep kotlinx.serialization generated serializers for the encrypted address book.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.veil.vault.data.** { *; }

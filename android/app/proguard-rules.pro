# Bansho release shrinker rules.
#
# The libraries in use (Compose, Room, androidx.ink) ship their own consumer
# rules, so this file only holds what is specific to the app or missing there.

# Keep readable stack traces in crash reports users may choose to share.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ML Kit finds its parts by the names in the manifest and makes each with its
# empty constructor. The rules it ships keep the classes but not that
# constructor, which R8 then drops: writing to type crashed in release builds.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}

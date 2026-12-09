# Bansho release shrinker rules.
#
# The libraries in use (Compose, Room, androidx.ink) ship their own consumer
# rules, so this file only holds what is specific to the app.

# Keep readable stack traces in crash reports users may choose to share.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

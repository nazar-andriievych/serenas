# App-specific R8 rules (D102). The libraries (Compose, Health Connect, AndroidX,
# coroutines) ship their own rules; the app uses no reflection, so none are needed yet.
# Keep file and line numbers so crash reports point at the right place.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

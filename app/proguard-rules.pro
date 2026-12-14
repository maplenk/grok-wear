# R8 shrinks the release build: it removes the unused parts of the libraries.
# It must not rename or move code. Problem reports (ProblemReport.where) name the class, method and line of
# si.zya.grokwear frames, and logs name exception classes. Renaming would make every report unreadable without
# this build's mapping file. Obfuscating adds nothing for an open-source app.
-dontobfuscate
# Optimization stays off, so methods aren't inlined away from the frames a report names. AGP 9 only accepts
# proguard-android-optimize.txt as the default file, so this is now said here rather than inherited.
-dontoptimize
-keepattributes SourceFile,LineNumberTable

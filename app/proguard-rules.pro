# R8 shrinks the release build: it removes the unused parts of the libraries.
# It must not rename or move code. Problem reports (ProblemReport.where) name the class, method and line of
# si.zya.grokwear frames, and logs name exception classes. Renaming would make every report unreadable without
# this build's mapping file. Obfuscating adds nothing for an open-source app.
-dontobfuscate
# proguard-android.txt already turns optimization off (-dontoptimize), so methods aren't inlined away from the
# frames a report names.
-keepattributes SourceFile,LineNumberTable

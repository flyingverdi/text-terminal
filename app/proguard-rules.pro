# The app is open source, so names are kept: crash traces (see CrashLog and
# the `crash` command) then point at real classes and lines. R8 still removes
# unused code and optimises.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

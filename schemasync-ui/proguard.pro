# SchemaSync ProGuard Obfuscation Rules (Java 21)
# Obfuscates com.dbtool.* application code while keeping third-party libraries,
# entry points, enums, and Jackson JSON models intact.

-dontshrink
-dontoptimize
-dontnote
-dontwarn **
-ignorewarnings
-useuniqueclassmembernames
-keeppackagenames com.dbtool.model,com.dbtool.config,com.dbtool.core.config,com.dbtool.core.model
-adaptclassstrings
-keepattributes Exceptions,InnerClasses,Signature,EnclosingMethod,*Annotation*

# Keep entry point and public Main API
-keep public class com.dbtool.Main {
    public static void main(java.lang.String[]);
    public static final java.lang.String APP_VERSION;
}

# Keep Jackson-serialized models, config, and usage tracker data intact
-keep class com.dbtool.model.** { *; }
-keep class com.dbtool.config.** { *; }
-keep class com.dbtool.core.config.** { *; }
-keep class com.dbtool.core.model.** { *; }
-keep class com.dbtool.panels.SchemaDriftDialog$SchemaSnapshot* { *; }
-keep class com.dbtool.panels.SchemaDriftDialog$TableSnapshot* { *; }
-keep class com.dbtool.panels.SchemaDriftDialog$ColumnSnapshot* { *; }
-keep class com.dbtool.panels.SchemaDriftDialog$IndexSnapshot* { *; }
-keep class com.dbtool.util.AppUsageTracker$* { *; }
-keep class com.dbtool.util.QueryHistory$* { *; }
-keep class com.dbtool.util.SessionRecoveryManager$* { *; }
-keep class com.dbtool.util.ConnectionProfile* { *; }
-keep class com.dbtool.util.SessionSnapshot* { *; }
-keepclassmembers class * {
    @com.fasterxml.jackson.annotation.* <fields>;
    @com.fasterxml.jackson.annotation.* <methods>;
}

# Keep enum values()/valueOf()
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep Serializable members
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# Keep native methods
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Keep all external third-party libraries untouched (Swing L&F, JDBC, POI, PDF, Terminal, etc.)
-keep class !com.dbtool.** { *; }
-keep interface !com.dbtool.** { *; }

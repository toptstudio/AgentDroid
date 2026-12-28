# Android creates the launcher activity from AndroidManifest.xml.
-keep class studio.topt.agentdroid.MainActivity { *; }

# Keep runtime metadata needed by Android and JSON processing.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,LineNumberTable,SourceFile

-printmapping .build/reports/mapping.txt
-printusage .build/reports/removed-code.txt

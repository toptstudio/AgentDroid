# Android instantiates Activity subclasses by their manifest component names.
# Keep their names and members stable across R8 optimization.
-keep class studio.topt.agentdroid.** extends android.app.Activity { *; }

# Keep runtime metadata required by annotations, reflection and Kotlin libraries.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,LineNumberTable,SourceFile

-printusage .build/reports/removed-code.txt

# Keep only the Android components and constructors named by the manifest.
# allowoptimization lets R8 optimize class implementation while preserving component names.
-keep,allowoptimization class studio.topt.agentdroid.MainActivity {
    public <init>();
}
-keep,allowoptimization class studio.topt.agentdroid.SignalSettingsActivity {
    public <init>();
}
-keep,allowoptimization class studio.topt.agentdroid.SignalAccessActivity {
    public <init>();
}
-keep,allowoptimization class studio.topt.agentdroid.AgentStatusService {
    public <init>();
}

# Android framework entry points must retain their names and callable signatures.
# Ordinary Activity methods are deliberately not kept, allowing R8 to shrink and obfuscate them.
-keepclassmembers,allowoptimization class studio.topt.agentdroid.** extends android.app.Activity {
    protected void onCreate(android.os.Bundle);
    protected void onNewIntent(android.content.Intent);
    protected void onResume();
    protected void onPause();
    protected void onSaveInstanceState(android.os.Bundle);
    public void onBackPressed();
    protected void onDestroy();
}
-keepclassmembers,allowoptimization class studio.topt.agentdroid.AgentStatusService {
    public void onCreate();
    public int onStartCommand(android.content.Intent, int, int);
    public void onTaskRemoved(android.content.Intent);
    public void onDestroy();
    public android.os.IBinder onBind(android.content.Intent);
}

# Keep runtime metadata required by annotations, reflection and Kotlin libraries.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,LineNumberTable,SourceFile

-printusage .build/reports/removed-code.txt

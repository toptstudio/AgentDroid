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
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,LineNumberTable,SourceFile
-printusage .build/reports/removed-code.txt

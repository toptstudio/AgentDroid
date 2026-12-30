package studio.topt.agentdroid;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

public final class AppAppearance {
    private static final String PREFS = "agentdroid_settings";
    private static final String PREF_THEME = "theme_mode";

    private AppAppearance() { }

    public static boolean isDark(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String mode = preferences.getString(PREF_THEME, "system");
        if ("dark".equalsIgnoreCase(mode)) return true;
        if ("light".equalsIgnoreCase(mode)) return false;
        int nightMode = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return nightMode == Configuration.UI_MODE_NIGHT_YES;
    }
}

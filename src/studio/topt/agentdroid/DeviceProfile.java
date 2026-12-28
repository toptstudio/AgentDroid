package studio.topt.agentdroid;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

import org.json.JSONObject;

public final class DeviceProfile {
    private DeviceProfile() { }

    public static JSONObject collect(Context context) {
        JSONObject profile = new JSONObject();
        try {
            profile.put("manufacturer", clean(Build.MANUFACTURER));
            profile.put("brand", clean(Build.BRAND));
            profile.put("model", clean(Build.MODEL));
            profile.put("device", clean(Build.DEVICE));
            profile.put("product", clean(Build.PRODUCT));
            profile.put("android_release", clean(Build.VERSION.RELEASE));
            profile.put("android_sdk", Build.VERSION.SDK_INT);
            PackageInfo app = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            profile.put("app_version", clean(app.versionName));
            profile.put("app_version_code", Build.VERSION.SDK_INT >= 28 ? app.getLongVersionCode() : app.versionCode);
        } catch (Exception ignored) {
        }
        return profile;
    }

    public static String summary(JSONObject profile) {
        if (profile == null) return "Device model has not synced to the Signal Worker yet.";
        String manufacturer = profile.optString("manufacturer", "").trim();
        String model = profile.optString("model", "").trim();
        String release = profile.optString("android_release", "").trim();
        String sdk = profile.has("android_sdk") ? "API " + profile.optInt("android_sdk") : "";
        String version = profile.optString("app_version", "").trim();
        String hardware = model;
        if (!manufacturer.isEmpty() && !model.toLowerCase().startsWith(manufacturer.toLowerCase())) hardware = (manufacturer + " " + model).trim();
        if (hardware.isEmpty()) hardware = "Unknown Android device";
        StringBuilder result = new StringBuilder(hardware);
        if (!release.isEmpty()) result.append(" · Android ").append(release);
        if (!sdk.isEmpty()) result.append(" (").append(sdk).append(")");
        if (!version.isEmpty()) result.append(" · AgentDroid ").append(version);
        return result.toString();
    }

    private static String clean(String value) {
        if (value == null) return "";
        String cleaned = value.replace('\n', ' ').replace('\r', ' ').trim();
        return cleaned.substring(0, Math.min(cleaned.length(), 80));
    }
}

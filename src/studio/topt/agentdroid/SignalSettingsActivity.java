package studio.topt.agentdroid;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import studio.topt.agentdroid.bridge.SignalBridgeClient;
import studio.topt.agentdroid.security.BridgeCredentialStore;

public final class SignalSettingsActivity extends Activity {
    private static final String PREFS = "agentdroid_settings";
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private EditText baseUrl;
    private EditText controlCode;
    private EditText setupCode;
    private TextView status;
    private TextView accessUrl;
    private Button pairButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildScreen();
        loadSavedValues();
        installPersistenceListeners();
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(24));
        root.setBackgroundColor(0xfff6f8fc);
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("HTTPS Signal Bridge");
        title.setTextColor(0xff182235);
        title.setTextSize(21);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(title);

        root.addView(text("Create a private URL for ChatGPT. Opening that URL only starts a pending approval. It does not grant access. Each requester receives a separate one-time 20-digit challenge that you must enter in AgentDroid and explicitly accept."));
        root.addView(label("This Android device"));
        root.addView(text(DeviceProfile.summary(DeviceProfile.collect(this)) + ". No serial number, IMEI or Android ID is collected."));
        root.addView(text("Java network transport: HTTP/2 over TLS when available, with HTTP/1.1 fallback. The Cloudflare Worker remains the server; this phone does not open an inbound network port."));

        root.addView(label("Cloudflare Worker HTTPS URL"));
        baseUrl = field("https://your-worker.workers.dev", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        root.addView(baseUrl);

        root.addView(label("12-digit control code"));
        controlCode = field("Exactly 12 decimal digits", InputType.TYPE_CLASS_NUMBER);
        controlCode.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        controlCode.setSingleLine(true);
        root.addView(controlCode);
        root.addView(text("Your 12-digit URL code is saved encrypted on this device as soon as it is complete. The Worker setup secret is never saved by the app."));

        Button generate = button("Generate new 12-digit URL code");
        root.addView(generate);
        generate.setOnClickListener(v -> generateControlCode());

        root.addView(label("One-time server setup secret"));
        setupCode = field("Cloudflare Worker SETUP_CODE (24+ characters)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(setupCode);
        root.addView(text("The SETUP_CODE is separate from the URL code. Set it as a Cloudflare Worker secret. It is used only to pair or replace this Android device. Never share it with ChatGPT."));

        pairButton = button("Pair and activate private URL");
        root.addView(pairButton);
        pairButton.setOnClickListener(v -> pair());

        status = text("Not paired.");
        root.addView(status);

        root.addView(label("Private URL to share with ChatGPT"));
        accessUrl = text("Pair this app to create your private URL.");
        accessUrl.setTextIsSelectable(true);
        root.addView(accessUrl);
        Button history = button("Connection history & blocked IPs");
        root.addView(history);
        history.setOnClickListener(v -> {
            try {
                startActivity(new android.content.Intent(this, SignalAccessActivity.class));
            } catch (RuntimeException error) {
                Toast.makeText(this, "Could not open connection history: " + error.getClass().getSimpleName(),
                        Toast.LENGTH_LONG).show();
            }
        });

        Button copy = button("Copy private URL");
        root.addView(copy);
        copy.setOnClickListener(v -> copyAccessUrl());

        TextView warning = text("Security: the 12-digit code only opens a verification request. The 20-digit challenge must be confirmed in this app. Accept this AI grants one 12-hour session. Reject this AI permanently denies that request. This verifies the approved browser session, not the requester's real-world identity.");
        warning.setTextColor(0xff8a4b16);
        root.addView(warning);
        setContentView(scroll);
    }

    private void loadSavedValues() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        baseUrl.setText(prefs.getString("signal_bridge_url", ""));
        try {
            String saved = BridgeCredentialStore.readControlCode(this);
            if (saved.length() == 12) {
                controlCode.setText(saved);
                String base = SignalBridgeClient.normalizeBaseUrl(baseUrl.getText().toString());
                if (base != null) accessUrl.setText(base + "/secret=" + saved + "/");
                status.setText("A 12-digit control code is stored encrypted on this phone.");
            }
        } catch (Exception e) {
            status.setText("Could not read encrypted bridge credentials: " + e.getMessage());
        }
    }

    private void installPersistenceListeners() {
        baseUrl.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable editable) {
                String base = SignalBridgeClient.normalizeBaseUrl(editable.toString());
                if (base == null) return;
                SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
                String previousBase = prefs.getString("signal_bridge_url", "");
                if (!base.equals(previousBase)) {
                    try { BridgeCredentialStore.saveDeviceToken(SignalSettingsActivity.this, ""); }
                    catch (Exception e) {
                        status.setText("Could not clear the previous server pairing: " + e.getMessage());
                        return;
                    }
                    status.setText("Server address changed. Pair this device with the new Worker URL.");
                }
                prefs.edit().putString("signal_bridge_url", base).apply();
                refreshPrivateUrlPreview(base);
            }
        });
        controlCode.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable editable) {
                String candidate = editable.toString().trim();
                if (!isControlCode(candidate)) return;
                try {
                    String previous = BridgeCredentialStore.readControlCode(SignalSettingsActivity.this);
                    if (!candidate.equals(previous)) {
                        BridgeCredentialStore.saveDeviceToken(SignalSettingsActivity.this, "");
                    }
                    BridgeCredentialStore.saveControlCode(SignalSettingsActivity.this, candidate);
                    String base = SignalBridgeClient.normalizeBaseUrl(baseUrl.getText().toString());
                    refreshPrivateUrlPreview(base);
                    status.setText("12-digit URL code saved encrypted on this phone. Pair to activate it.");
                } catch (Exception e) {
                    status.setText("Could not securely save the URL code: " + e.getMessage());
                }
            }
        });
    }

    private void refreshPrivateUrlPreview(String normalizedBase) {
        if (normalizedBase == null) return;
        String code = controlCode.getText().toString().trim();
        if (isControlCode(code)) accessUrl.setText(normalizedBase + "/secret=" + code + "/");
    }

    private static boolean isControlCode(String value) {
        if (value == null || value.length() != 12) return false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < '0' || ch > '9') return false;
        }
        return true;
    }

    private void generateControlCode() {
        SecureRandom random = new SecureRandom();
        StringBuilder code = new StringBuilder(12);
        code.append((char) ('1' + random.nextInt(9)));
        while (code.length() < 12) code.append((char) ('0' + random.nextInt(10)));
        controlCode.setText(code.toString());
        status.setText("New 12-digit URL code generated. Pair to activate it.");
    }

    private void pair() {
        String base = SignalBridgeClient.normalizeBaseUrl(baseUrl.getText().toString());
        String code = controlCode.getText().toString().trim();
        String setup = setupCode.getText().toString().trim();
        if (base == null) {
            baseUrl.setError("Enter a valid HTTPS Worker address.");
            return;
        }
        if (!isControlCode(code)) {
            controlCode.setError("Enter exactly 12 decimal digits, or generate a code.");
            return;
        }
        if (setup.length() < 24) {
            setupCode.setError("Use the SETUP_CODE configured on the Worker (at least 24 characters).");
            return;
        }

        try {
            BridgeCredentialStore.saveControlCode(this, code);
            boolean urlSaved = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString("signal_bridge_url", base).commit();
            if (!urlSaved) throw new IllegalStateException("Could not save the Signal server address.");
            refreshPrivateUrlPreview(base);
        } catch (Exception e) {
            status.setText("Could not save the pairing details securely: " + e.getMessage());
            return;
        }

        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        StringBuilder token = new StringBuilder(64);
        for (byte value : bytes) token.append(String.format(Locale.US, "%02x", value & 0xff));
        Arrays.fill(bytes, (byte) 0);

        pairButton.setEnabled(false);
        status.setText("Pairing securely with the HTTPS Worker…");
        final String deviceToken = token.toString();
        executor.execute(() -> {
            try {
                JSONObject response = SignalBridgeClient.pair(base, setup, code, deviceToken);
                if (!response.optBoolean("paired")) throw new IllegalStateException("The server did not confirm pairing.");
                try { SignalBridgeClient.updateDeviceProfile(base, deviceToken, DeviceProfile.collect(this)); }
                catch (Exception ignored) { }
                BridgeCredentialStore.saveControlCode(this, code);
                BridgeCredentialStore.saveDeviceToken(this, deviceToken);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString("signal_bridge_url", base).apply();
                runOnUiThread(() -> {
                    pairButton.setEnabled(true);
                    accessUrl.setText(base + "/secret=" + code + "/");
                    status.setText("PAIRED · 12-digit URL code · " + SignalBridgeClient.getLastProtocolLabel()
                            + " transport · device token encrypted on this phone. All previous sessions have been invalidated.");
                    Toast.makeText(this, "Signal Bridge paired. A 20-digit approval is required for each new AI session.", Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    pairButton.setEnabled(true);
                    status.setText("Pairing failed: " + e.getMessage());
                });
            }
        });
    }

    private void copyAccessUrl() {
        String value = accessUrl.getText().toString().trim();
        String deviceToken;
        try { deviceToken = BridgeCredentialStore.readDeviceToken(this); }
        catch (Exception e) { deviceToken = ""; }
        if (!value.startsWith("https://") || value.contains("Pair this app") || deviceToken.isEmpty()) {
            Toast.makeText(this, "Pair AgentDroid before copying the private URL.", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("AgentDroid private URL", value));
            Toast.makeText(this, "Private URL copied.", Toast.LENGTH_SHORT).show();
        }
    }

    private TextView label(String value) {
        TextView view = text(value);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(0, dp(14), 0, dp(4));
        return view;
    }

    private TextView text(String value) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(0xff45536a);
        view.setTextSize(13);
        view.setPadding(0, dp(7), 0, dp(7));
        return view;
    }

    private EditText field(String hint, int inputType) {
        EditText edit = new EditText(this);
        edit.setSingleLine(true);
        edit.setTextSize(14);
        edit.setTextColor(0xff182235);
        edit.setHintTextColor(0xff78869b);
        edit.setHint(hint);
        edit.setInputType(inputType);
        edit.setPadding(dp(10), 0, dp(10), 0);
        edit.setBackgroundColor(0xffffffff);
        edit.setMinHeight(dp(46));
        return edit;
    }

    private Button button(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setGravity(Gravity.CENTER);
        return button;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}

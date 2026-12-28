package studio.topt.agentdroid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.security.SecureRandom;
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
    private RadioButton twelveDigits;
    private RadioButton twentyDigits;
    private TextView status;
    private TextView accessUrl;
    private Button pairButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildScreen();
        loadSavedValues();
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

        TextView explanation = text("Pair this Android app with your private HTTPS Worker. The control code is the secret you may share with ChatGPT. The device token stays encrypted on this phone.");
        root.addView(explanation);

        root.addView(label("Cloudflare Worker HTTPS URL"));
        baseUrl = field("https://your-worker.workers.dev", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        root.addView(baseUrl);

        root.addView(label("Control code length"));
        RadioGroup modes = new RadioGroup(this);
        modes.setOrientation(RadioGroup.HORIZONTAL);
        twelveDigits = new RadioButton(this);
        twelveDigits.setText("12 digits");
        twelveDigits.setTextColor(0xff182235);
        twentyDigits = new RadioButton(this);
        twentyDigits.setText("20 digits · stronger");
        twentyDigits.setTextColor(0xff182235);
        modes.addView(twelveDigits);
        modes.addView(twentyDigits);
        modes.check(twelveDigits.getId() == View.NO_ID ? View.generateViewId() : twelveDigits.getId());
        root.addView(modes);
        twelveDigits.setChecked(true);
        modes.setOnCheckedChangeListener((group, checkedId) -> {
            int length = checkedId == twentyDigits.getId() ? 20 : 12;
            String existing = controlCode.getText().toString().trim();
            if (!existing.isEmpty() && existing.length() != length) controlCode.setText("");
        });

        root.addView(label("Control code (generate or enter manually)"));
        controlCode = field("Exactly 12 or 20 digits", InputType.TYPE_CLASS_NUMBER);
        controlCode.setSingleLine(true);
        root.addView(controlCode);
        Button generate = button("Generate secure control code");
        root.addView(generate);
        generate.setOnClickListener(v -> generateControlCode());

        root.addView(label("One-time server setup code"));
        setupCode = field("The SETUP_CODE configured on your Worker", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(setupCode);

        TextView setupHelp = text("This setup code is separate from your 12/20-digit control code. Set it once as the Cloudflare Worker secret named SETUP_CODE. It is only used to pair or replace this phone.");
        root.addView(setupHelp);

        pairButton = button("Pair and activate HTTPS access");
        root.addView(pairButton);
        pairButton.setOnClickListener(v -> pair());

        status = text("Not paired.");
        root.addView(status);

        root.addView(label("Private access URL to share with ChatGPT"));
        accessUrl = text("Pair the app to create your access URL.");
        accessUrl.setTextIsSelectable(true);
        root.addView(accessUrl);
        Button copy = button("Copy private access URL");
        root.addView(copy);
        copy.setOnClickListener(v -> copyAccessUrl());

        TextView warning = text("Keep the access URL private. Anyone who obtains it can request the allowed read-only commands. The 20-digit mode is recommended. The phone receives commands while AgentDroid is open in the foreground.");
        warning.setTextColor(0xff8a4b16);
        root.addView(warning);
        setContentView(scroll);

        modes.setOnCheckedChangeListener((group, checkedId) -> {
            if (controlCode == null) return;
            int length = checkedId == twentyDigits.getId() ? 20 : 12;
            String existing = controlCode.getText().toString().trim();
            if (!existing.isEmpty() && existing.length() != length) controlCode.setText("");
        });
    }

    private void loadSavedValues() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        baseUrl.setText(prefs.getString("signal_bridge_url", ""));
        try {
            String saved = BridgeCredentialStore.readControlCode(this);
            controlCode.setText(saved);
            if (saved.length() == 20) twentyDigits.setChecked(true);
            else twelveDigits.setChecked(true);
            if (!saved.isEmpty()) {
                String base = SignalBridgeClient.normalizeBaseUrl(baseUrl.getText().toString());
                if (base != null) accessUrl.setText(base + "/secret=" + saved + "/");
            }
        } catch (Exception e) {
            status.setText("Could not read encrypted bridge credentials: " + e.getMessage());
        }
    }

    private void generateControlCode() {
        int length = twentyDigits.isChecked() ? 20 : 12;
        SecureRandom random = new SecureRandom();
        StringBuilder code = new StringBuilder(length);
        code.append((char) ('1' + random.nextInt(9)));
        while (code.length() < length) code.append((char) ('0' + random.nextInt(10)));
        controlCode.setText(code.toString());
        status.setText("New " + length + "-digit control code generated. Pairing will activate it on the server.");
    }

    private void pair() {
        String base = SignalBridgeClient.normalizeBaseUrl(baseUrl.getText().toString());
        String code = controlCode.getText().toString().trim();
        String setup = setupCode.getText().toString();
        int expectedLength = twentyDigits.isChecked() ? 20 : 12;
        if (base == null) {
            baseUrl.setError("Enter a valid HTTPS Worker address.");
            return;
        }
        if (code.length() != expectedLength || !code.matches("\\d{" + expectedLength + "}")) {
            controlCode.setError("Enter exactly " + expectedLength + " numeric digits, or generate a code.");
            return;
        }
        if (setup.trim().length() < 12) {
            setupCode.setError("Enter the one-time SETUP_CODE configured on your Worker.");
            return;
        }

        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        StringBuilder deviceToken = new StringBuilder(64);
        for (byte value : bytes) deviceToken.append(String.format(java.util.Locale.US, "%02x", value & 0xff));
        java.util.Arrays.fill(bytes, (byte) 0);

        pairButton.setEnabled(false);
        status.setText("Pairing securely with the HTTPS Worker…");
        final String token = deviceToken.toString();
        executor.execute(() -> {
            try {
                JSONObject response = SignalBridgeClient.pair(base, setup, code, token);
                if (!response.optBoolean("paired")) throw new IllegalStateException("The server did not confirm pairing.");
                BridgeCredentialStore.saveControlCode(this, code);
                BridgeCredentialStore.saveDeviceToken(this, token);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("signal_bridge_url", base).apply();
                runOnUiThread(() -> {
                    pairButton.setEnabled(true);
                    String url = base + "/secret=" + code + "/";
                    accessUrl.setText(url);
                    status.setText("PAIRED · " + code.length() + "-digit access code · device token encrypted on this phone.");
                    Toast.makeText(this, "AgentDroid Signal Bridge paired.", Toast.LENGTH_LONG).show();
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
        if (!value.startsWith("https://") || value.contains("Pair the app")) {
            Toast.makeText(this, "Pair AgentDroid before copying the access URL.", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("AgentDroid private access URL", value));
            Toast.makeText(this, "Private access URL copied.", Toast.LENGTH_SHORT).show();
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

package studio.topt.agentdroid;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import studio.topt.agentdroid.bridge.SignalBridgeClient;
import studio.topt.agentdroid.security.BridgeCredentialStore;

public final class SignalAccessActivity extends Activity {
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private LinearLayout list;
    private TextView status;
    private boolean blockedTab;
    private boolean destroyed;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(18);
        root.setPadding(padding, padding, padding, dp(24));
        root.setBackgroundColor(0xfff5f7fb);
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Connection history & access control");
        title.setTextSize(20);
        title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        title.setTextColor(0xff172338);
        root.addView(title);

        TextView note = new TextView(this);
        note.setText("Review incoming IPs, browser details and decisions. Blocking an IP may also affect people sharing that network or VPN.");
        note.setTextColor(0xff536176);
        root.addView(note);

        LinearLayout tabs = new LinearLayout(this);
        Button history = button("History");
        Button blocked = button("Blocked IPs");
        tabs.addView(history, new LinearLayout.LayoutParams(0, -2, 1));
        tabs.addView(blocked, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(tabs);

        Button add = button("Block IP manually");
        root.addView(add);
        status = new TextView(this);
        root.addView(status);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        setContentView(scroll);

        history.setOnClickListener(v -> load(false));
        blocked.setOnClickListener(v -> load(true));
        add.setOnClickListener(v -> askIp());
        load(false);
    }

    private Button button(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setAllCaps(false);
        return button;
    }

    private void load(boolean showBlocked) {
        blockedTab = showBlocked;
        status.setText("Loading…");
        list.removeAllViews();

        String base = getSharedPreferences("agentdroid_settings", MODE_PRIVATE)
                .getString("signal_bridge_url", "");
        if (SignalBridgeClient.normalizeBaseUrl(base) == null) {
            status.setText("Signal is not configured. Open Signal settings and pair this phone first.");
            return;
        }

        submit(() -> {
            JSONObject data = null;
            String error = null;
            try {
                String token = BridgeCredentialStore.readDeviceToken(getApplicationContext());
                if (token.isEmpty()) throw new IllegalStateException("This phone is not paired with the Signal Worker.");
                data = showBlocked
                        ? SignalBridgeClient.getBlocklist(base, token)
                        : SignalBridgeClient.getHistory(base, token);
            } catch (Exception e) {
                error = safeMessage(e);
            }

            final JSONObject response = data;
            final String failure = error;
            runOnUiThread(() -> {
                if (destroyed || isFinishing()) return;
                list.removeAllViews();
                if (failure != null) {
                    status.setText("Could not load Signal records: " + failure);
                    return;
                }

                JSONArray entries = response == null ? null
                        : response.optJSONArray(showBlocked ? "blocked" : "requests");
                int count = entries == null ? 0 : entries.length();
                String transport = SignalBridgeClient.getLastProtocolLabel();
                String summary = showBlocked ? "Blocked IPs: " + count
                        : "Connection attempts: " + count + "\nAgentDroid handset: "
                        + DeviceProfile.summary(response.optJSONObject("device_profile"));
                status.setText(summary + "\nSecure transport: " + transport);

                for (int i = 0; i < count; i++) {
                    JSONObject item = entries.optJSONObject(i);
                    if (item != null) addRow(item, showBlocked);
                }
                if (count == 0) {
                    TextView empty = new TextView(this);
                    empty.setText("No records yet.");
                    list.addView(empty);
                }
            });
        });
    }

    private void addRow(JSONObject item, boolean showBlocked) {
        String ip = item.optString(showBlocked ? "display_ip" : "requester_ip", "Unavailable");
        String agent = item.optString(showBlocked ? "note" : "requester_agent", "Unknown browser");
        String state = showBlocked ? "BLOCKED" : item.optString("status", "unknown").toUpperCase();
        long timestamp = item.optLong(showBlocked ? "blocked_at" : "created_at", 0);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.setBackgroundColor(0xffffffff);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.bottomMargin = dp(8);
        list.addView(card, cardParams);

        TextView details = new TextView(this);
        details.setText(ip + " · " + state
                + "\nReported device: " + (showBlocked ? "—"
                : item.optString("requester_device", "Not reported by browser"))
                + "\n" + (timestamp > 0
                ? DateFormat.getDateTimeInstance().format(new Date(timestamp)) : "")
                + "\n" + agent);
        details.setTextColor(0xff172338);
        card.addView(details);

        Button action = button(showBlocked ? "Unblock IP" : "Block IP");
        card.addView(action);
        action.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle((showBlocked ? "Unblock " : "Block ") + ip + "?")
                .setMessage("IP filtering can affect multiple people on shared networks. Blocking revokes matching pending and active sessions.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(showBlocked ? "Unblock" : "Block",
                        (dialog, which) -> setBlocked(ip, !showBlocked))
                .show());
    }

    private void askIp() {
        EditText field = new EditText(this);
        field.setHint("Public IPv4 or IPv6");
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        field.setSingleLine(true);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64)});
        new AlertDialog.Builder(this)
                .setTitle("Block IP")
                .setView(field)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Block", (dialog, which) -> {
                    String value = field.getText().toString().trim();
                    if (value.isEmpty()) {
                        Toast.makeText(this, "Enter an IP address.", Toast.LENGTH_SHORT).show();
                    } else {
                        setBlocked(value, true);
                    }
                })
                .show();
    }

    private void setBlocked(String ip, boolean block) {
        String base = getSharedPreferences("agentdroid_settings", MODE_PRIVATE)
                .getString("signal_bridge_url", "");
        submit(() -> {
            String failure = null;
            try {
                String token = BridgeCredentialStore.readDeviceToken(getApplicationContext());
                if (token.isEmpty()) throw new IllegalStateException("This phone is not paired with the Signal Worker.");
                SignalBridgeClient.setBlocked(base, token, ip, block);
            } catch (Exception e) {
                failure = safeMessage(e);
            }

            final String error = failure;
            runOnUiThread(() -> {
                if (destroyed || isFinishing()) return;
                if (error != null) {
                    Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, block ? "Blocked; matching sessions revoked." : "Unblocked.",
                            Toast.LENGTH_SHORT).show();
                }
                load(blockedTab);
            });
        });
    }

    private void submit(Runnable operation) {
        if (destroyed || pool.isShutdown()) return;
        try {
            pool.execute(operation);
        } catch (RejectedExecutionException ignored) {
            if (!destroyed && !isFinishing()) {
                status.setText("Signal operation was cancelled. Reopen this screen and retry.");
            }
        }
    }

    private String safeMessage(Exception error) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) return error.getClass().getSimpleName();
        return message.length() > 300 ? message.substring(0, 300) : message;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        pool.shutdownNow();
        super.onDestroy();
    }
}

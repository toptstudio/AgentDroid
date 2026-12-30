package studio.topt.agentdroid;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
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
    private Button historyButton;
    private Button blockedButton;
    private boolean blockedTab;
    private boolean destroyed;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        final int background = 0xfff4f7fb;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(background);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(16), dp(18), dp(28));

        addHeader(root);
        LinearLayout intro = card(root);
        TextView introText = text("Review incoming connection attempts and blocked addresses. Blocking an IP may also affect other people who share that network or VPN.");
        introText.setTextColor(0xff617188);
        introText.setTextSize(13);
        intro.addView(introText);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabs.setBackground(roundRect(0xffe9eef4, 13, 0xffe9eef4));
        LinearLayout.LayoutParams tabsParams = matchWrap();
        tabsParams.topMargin = dp(14);
        root.addView(tabs, tabsParams);

        historyButton = button("History");
        blockedButton = button("Blocked IPs");
        tabs.addView(historyButton, new LinearLayout.LayoutParams(0, dp(48), 1f));
        LinearLayout.LayoutParams blockedParams = new LinearLayout.LayoutParams(0, dp(48), 1f);
        blockedParams.leftMargin = dp(4);
        tabs.addView(blockedButton, blockedParams);
        historyButton.setOnClickListener(v -> load(false));
        blockedButton.setOnClickListener(v -> load(true));

        Button add = button("Block IP manually");
        add.setBackground(roundRect(0xffe7f4f2, 12, 0xffc6e4df));
        add.setTextColor(0xff087f78);
        LinearLayout.LayoutParams addParams = matchWrap();
        addParams.topMargin = dp(12);
        root.addView(add, addParams);
        add.setOnClickListener(v -> askIp());

        LinearLayout statusCard = card(root);
        statusCard.setBackground(roundRect(0xffedf6f4, 12, 0xffd8eae6));
        status = text("Loading connection records…");
        status.setTextColor(0xff245d57);
        status.setTextSize(13);
        statusCard.addView(status);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams listParams = matchWrap();
        listParams.topMargin = dp(4);
        root.addView(list, listParams);

        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        SystemBarInsets.apply(this, scroll, background, 0, 0, 0, 0, true);
        load(false);
    }

    private void addHeader(LinearLayout parent) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams params = matchWrap();
        params.bottomMargin = dp(18);
        parent.addView(header, params);

        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_arrow_back);
        back.setColorFilter(0xff25364b);
        back.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setBackground(roundRect(Color.WHITE, 14, 0xffe4eaf1));
        back.setContentDescription("Back");
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        back.setOnClickListener(v -> finish());

        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        titleBlock.setPadding(dp(12), 0, 0, 0);
        header.addView(titleBlock, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView eyebrow = text("PRIVATE CONNECTIVITY");
        eyebrow.setTextColor(0xff087f78);
        eyebrow.setTextSize(10);
        eyebrow.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleBlock.addView(eyebrow);

        TextView title = text("Connection history");
        title.setTextColor(0xff172638);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleBlock.addView(title);
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(13), dp(14), dp(13));
        card.setBackground(roundRect(Color.WHITE, 15, 0xffe5ebf2));
        LinearLayout.LayoutParams params = matchWrap();
        params.topMargin = dp(12);
        parent.addView(card, params);
        return card;
    }

    private Button button(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(Color.WHITE);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setBackground(roundRect(0xff087f78, 12, 0xff087f78));
        return button;
    }

    private void updateTabs(boolean showBlocked) {
        if (historyButton == null || blockedButton == null) return;
        historyButton.setBackground(roundRect(showBlocked ? Color.TRANSPARENT : Color.WHITE,
                10, showBlocked ? Color.TRANSPARENT : 0xffdce4ed));
        historyButton.setTextColor(showBlocked ? 0xff64748b : 0xff087f78);
        blockedButton.setBackground(roundRect(showBlocked ? Color.WHITE : Color.TRANSPARENT,
                10, showBlocked ? 0xffdce4ed : Color.TRANSPARENT));
        blockedButton.setTextColor(showBlocked ? 0xff087f78 : 0xff64748b);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private GradientDrawable roundRect(int color, int radiusDp, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        if (strokeColor != Color.TRANSPARENT) drawable.setStroke(dp(1), strokeColor);
        return drawable;
    }

    private TextView text(String value) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(0xff45536a);
        view.setTextSize(13);
        view.setPadding(0, dp(3), 0, dp(3));
        return view;
    }

    private void load(boolean showBlocked) {
        blockedTab = showBlocked;
        updateTabs(showBlocked);
        status.setText("Loading records securely…");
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
                    TextView empty = text("No records yet. New connection requests will appear here.");
                    empty.setTextColor(0xff718198);
                    empty.setPadding(dp(8), dp(20), dp(8), dp(20));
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
        card.setPadding(dp(15), dp(13), dp(15), dp(13));
        card.setBackground(roundRect(Color.WHITE, 15, 0xffe5ebf2));
        LinearLayout.LayoutParams cardParams = matchWrap();
        cardParams.topMargin = dp(10);
        list.addView(card, cardParams);

        LinearLayout headline = new LinearLayout(this);
        headline.setOrientation(LinearLayout.HORIZONTAL);
        headline.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(headline, matchWrap());

        TextView address = text(ip);
        address.setTextColor(0xff172638);
        address.setTextSize(15);
        address.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        headline.addView(address, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = text(state);
        badge.setTextColor(showBlocked ? 0xffa63c3c : 0xff087f78);
        badge.setTextSize(10);
        badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        badge.setPadding(dp(9), dp(5), dp(9), dp(5));
        badge.setBackground(roundRect(showBlocked ? 0xffffeeee : 0xffe8f5f2,
                8, Color.TRANSPARENT));
        headline.addView(badge);

        String reportedDevice = showBlocked ? "—"
                : item.optString("requester_device", "Not reported by browser");
        TextView details = text("Reported device  ·  " + reportedDevice
                + "\n" + (timestamp > 0
                ? DateFormat.getDateTimeInstance().format(new Date(timestamp)) : "Time unavailable")
                + "\n" + agent);
        details.setTextColor(0xff617188);
        details.setTextSize(12);
        details.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams detailsParams = matchWrap();
        detailsParams.topMargin = dp(8);
        card.addView(details, detailsParams);

        Button action = button(showBlocked ? "Unblock IP" : "Block IP");
        action.setTextSize(12);
        if (!showBlocked) {
            action.setBackground(roundRect(0xfffff1ef, 10, 0xffffdfd9));
            action.setTextColor(0xffa64238);
        }
        LinearLayout.LayoutParams actionParams = matchWrap();
        actionParams.topMargin = dp(10);
        card.addView(action, actionParams);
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

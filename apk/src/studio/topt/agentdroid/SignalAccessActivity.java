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
    private boolean darkTheme;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        darkTheme = AppAppearance.isDark(this);
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);

        final int background = colorBackground();
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(background);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int widthDp = getResources().getConfiguration().screenWidthDp;
        int sidePadding = widthDp >= 760 ? Math.max(16, (widthDp - 720) / 2) : (widthDp >= 600 ? 32 : (widthDp >= 400 ? 24 : 16));
        root.setPadding(dp(sidePadding), dp(20), dp(sidePadding), dp(34));

        addHeader(root);
        LinearLayout intro = card(root);
        TextView introText = text("Review incoming connection attempts and blocked addresses. Blocking an IP may also affect other people who share that network or VPN.");
        introText.setTextColor(colorTextSecondary());
        introText.setTextSize(13);
        intro.addView(introText);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabs.setBackground(roundRect(colorTabsSurface(), 13, colorTabsSurface()));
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
        add.setBackground(roundRect(colorAccentSurface(), 12, colorAccentBorder()));
        add.setTextColor(colorAccent());
        LinearLayout.LayoutParams addParams = matchWrap();
        addParams.topMargin = dp(12);
        root.addView(add, addParams);
        add.setOnClickListener(v -> askIp());

        LinearLayout statusCard = card(root);
        statusCard.setBackground(roundRect(colorStatusSurface(), 12, colorStatusBorder()));
        status = text("Loading connection records…");
        status.setTextColor(colorStatusText());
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
        SystemBarInsets.apply(this, scroll, background, 0, 0, 0, 0, !darkTheme);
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
        back.setColorFilter(colorIcon());
        back.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setBackground(roundRect(colorSurface(), 14, colorBorder()));
        back.setContentDescription("Back");
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        back.setOnClickListener(v -> finish());

        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        titleBlock.setPadding(dp(12), 0, 0, 0);
        header.addView(titleBlock, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView eyebrow = text("PRIVATE CONNECTIVITY");
        eyebrow.setTextColor(colorAccent());
        eyebrow.setTextSize(10);
        eyebrow.setLetterSpacing(0.08f);
        eyebrow.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleBlock.addView(eyebrow);

        TextView title = text("Connection history");
        title.setTextColor(colorTextPrimary());
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleBlock.addView(title);
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(roundRect(colorSurface(), 18, colorBorder()));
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
        button.setMinHeight(dp(50));
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setBackground(roundRect(colorAccent(), 12, colorAccent()));
        return button;
    }

    private void updateTabs(boolean showBlocked) {
        if (historyButton == null || blockedButton == null) return;
        historyButton.setBackground(roundRect(showBlocked ? Color.TRANSPARENT : colorSurface(),
                10, showBlocked ? Color.TRANSPARENT : colorBorder()));
        historyButton.setTextColor(showBlocked ? colorTabInactive() : colorAccent());
        blockedButton.setBackground(roundRect(showBlocked ? colorSurface() : Color.TRANSPARENT,
                10, showBlocked ? colorBorder() : Color.TRANSPARENT));
        blockedButton.setTextColor(showBlocked ? colorAccent() : colorTabInactive());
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
        view.setTextColor(colorTextSecondary());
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
                    empty.setTextColor(colorMuted());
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
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(roundRect(colorSurface(), 17, colorBorder()));
        LinearLayout.LayoutParams cardParams = matchWrap();
        cardParams.topMargin = dp(10);
        list.addView(card, cardParams);

        LinearLayout headline = new LinearLayout(this);
        headline.setOrientation(LinearLayout.HORIZONTAL);
        headline.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(headline, matchWrap());

        TextView address = text(ip);
        address.setTextColor(colorTextPrimary());
        address.setTextSize(15);
        address.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        headline.addView(address, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = text(state);
        badge.setTextColor(showBlocked ? colorDangerText() : colorAccent());
        badge.setTextSize(10);
        badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        badge.setPadding(dp(9), dp(5), dp(9), dp(5));
        badge.setBackground(roundRect(showBlocked ? colorDangerSurface() : colorAccentSurface(),
                8, Color.TRANSPARENT));
        headline.addView(badge);

        String reportedDevice = showBlocked ? "—"
                : item.optString("requester_device", "Not reported by browser");
        TextView details = text("Reported device  ·  " + reportedDevice
                + "\n" + (timestamp > 0
                ? DateFormat.getDateTimeInstance().format(new Date(timestamp)) : "Time unavailable")
                + "\n" + agent);
        details.setTextColor(colorTextSecondary());
        details.setTextSize(13);
        details.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams detailsParams = matchWrap();
        detailsParams.topMargin = dp(8);
        card.addView(details, detailsParams);

        Button action = button(showBlocked ? "Unblock IP" : "Block IP");
        action.setTextSize(12);
        if (!showBlocked) {
            action.setBackground(roundRect(colorDangerSurface(), 10, colorDangerBorder()));
            action.setTextColor(colorDangerText());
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

    private int themeColor(int light, int dark) {
        return darkTheme ? dark : light;
    }

    private int colorBackground() { return themeColor(0xfff4f7fb, 0xff0a101c); }
    private int colorSurface() { return themeColor(Color.WHITE, 0xff121c2c); }
    private int colorTextPrimary() { return themeColor(0xff172638, 0xffe8eff8); }
    private int colorTextSecondary() { return themeColor(0xff45536a, 0xffa5b4ca); }
    private int colorMuted() { return themeColor(0xff718198, 0xff9aabc3); }
    private int colorIcon() { return themeColor(0xff25364b, 0xffe1e9f5); }
    private int colorAccent() { return themeColor(0xff087f78, 0xff52d3c2); }
    private int colorAccentSurface() { return themeColor(0xffe7f4f2, 0xff183d40); }
    private int colorAccentBorder() { return themeColor(0xffc6e4df, 0xff2b5a55); }
    private int colorTabsSurface() { return themeColor(0xffe9eef4, 0xff202c40); }
    private int colorBorder() { return themeColor(0xffe5ebf2, 0xff2b3a51); }
    private int colorStatusSurface() { return themeColor(0xffedf6f4, 0xff173b39); }
    private int colorStatusBorder() { return themeColor(0xffd8eae6, 0xff2b5a53); }
    private int colorStatusText() { return themeColor(0xff245d57, 0xffa7e8df); }
    private int colorTabInactive() { return themeColor(0xff64748b, 0xffa5b4ca); }
    private int colorDangerText() { return themeColor(0xffa64238, 0xffff938a); }
    private int colorDangerSurface() { return themeColor(0xffffeeee, 0xff3a252b); }
    private int colorDangerBorder() { return themeColor(0xffffdfd9, 0xff65343c); }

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

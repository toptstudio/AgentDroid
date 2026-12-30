package studio.topt.agentdroid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Build;
import android.os.PersistableBundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageButton;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import studio.topt.agentdroid.bridge.CloudflareProvisioner;
import studio.topt.agentdroid.bridge.SignalBridgeClient;
import studio.topt.agentdroid.security.BridgeCredentialStore;

public final class SignalSettingsActivity extends Activity {
    private static final String PREFS = "agentdroid_settings";
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private boolean darkTheme;
    private EditText baseUrl;
    private EditText controlCode;
    private EditText setupCode;
    private TextView setupNote;
    private Button restoreSetupSecretButton;
    private Button toggleSetupSecretButton;
    private Button copySetupSecretButton;
    private boolean setupSecretVisible;
    private TextView status;
    private TextView accessUrl;
    private Button pairButton;
    private Button testWorkerButton;
    private Button repairCloudflareButton;
    private TextView workerStatus;
    private EditText cloudflareAccountId;
    private EditText cloudflareCustomHostname;
    private EditText cloudflareApiToken;
    private ImageButton cloudflareAccountUnlockButton;
    private ImageButton cloudflareTokenUnlockButton;
    private boolean hasSavedCloudflareAccountId;
    private boolean hasSavedCloudflareApiToken;
    private boolean cloudflareAccountIdLocked;
    private boolean cloudflareApiTokenLocked;
    private Button verifyCloudflareButton;
    private Button deployCloudflareButton;
    private TextView cloudflareDeployStatus;
    private Button enableAiCrawlingButton;
    private TextView aiCrawlingStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        darkTheme = AppAppearance.isDark(this);
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);
        buildScreen();
        loadSavedValues();
        installPersistenceListeners();
    }

    private void buildScreen() {
        final int background = colorBackground();
        final int primary = colorTextPrimary();
        final int secondary = colorTextSecondary();
        final int accent = colorAccent();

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

        addHeader(root, "Signal settings", "PRIVATE CONNECTIVITY");
        TextView introduction = text("Pair this phone with your HTTPS Worker. Every new browser connection still requires your approval in AgentDroid.");
        introduction.setTextColor(secondary);
        introduction.setTextSize(14);
        introduction.setLineSpacing(dp(4), 1.02f);
        introduction.setLineSpacing(dp(3), 1f);
        root.addView(introduction, matchWrap());

        LinearLayout deviceCard = card(root);
        TextView deviceTitle = sectionHeading("THIS DEVICE");
        deviceCard.addView(deviceTitle);
        TextView device = text(DeviceProfile.summary(DeviceProfile.collect(this))
                + ". No serial number, IMEI or Android ID is collected.");
        device.setTextColor(secondary);
        device.setTextSize(13);
        deviceCard.addView(device);
        TextView transport = text("HTTPS transport · HTTP/2 when available, with HTTP/1.1 fallback");
        transport.setTextColor(accent);
        transport.setTextSize(12);
        transport.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        deviceCard.addView(transport);

        LinearLayout hostingCard = card(root);
        hostingCard.addView(sectionHeading("AUTOMATIC CLOUD HOSTING"));
        TextView hostingNote = text("A custom hostname in an active Cloudflare Websites zone is required. AgentDroid deploys directly to that hostname. It does not create, enable, disable or modify a workers.dev route; that address remains optional and can be managed separately in Cloudflare.");
        hostingNote.setTextColor(secondary);
        hostingCard.addView(hostingNote);

        hostingCard.addView(label("Custom hostname for AgentDroid"));
        cloudflareCustomHostname = field("signal.example.com", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        cloudflareCustomHostname.setSingleLine(true);
        hostingCard.addView(cloudflareCustomHostname, matchWrap());
        TextView hostnameNote = text("Enter a subdomain inside a root domain already active in Cloudflare Websites, for example agent.toptstudio.xyz (root zone: toptstudio.xyz). Cloudflare manages the DNS record automatically. When you confirm hosting, AgentDroid can transfer this exact hostname from its current Worker to the AgentDroid Worker; the old Worker script and its data are kept. All paths on this dedicated hostname go to AgentDroid. Do not enter a workers.dev address here.");
        hostnameNote.setTextColor(secondary);
        hostnameNote.setTextSize(12);
        hostingCard.addView(hostnameNote);

        hostingCard.addView(label("Cloudflare Account ID"));
        cloudflareAccountId = field("32-character Account ID", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        cloudflareAccountId.setSingleLine(true);
        hostingCard.addView(credentialInputRow(cloudflareAccountId, true), matchWrap());

        hostingCard.addView(label("Scoped Cloudflare API token"));
        cloudflareApiToken = field("Paste the complete active API token", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        cloudflareApiToken.setSingleLine(true);
        cloudflareApiToken.setSaveEnabled(false);
        hostingCard.addView(credentialInputRow(cloudflareApiToken, false), matchWrap());

        verifyCloudflareButton = button("Verify Cloudflare access");
        verifyCloudflareButton.setTextSize(13);
        verifyCloudflareButton.setTextColor(accent);
        verifyCloudflareButton.setBackground(roundRect(colorAccentSurface(), 12, colorAccentBorder()));
        LinearLayout.LayoutParams verifyParams = matchWrap();
        verifyParams.topMargin = dp(8);
        hostingCard.addView(verifyCloudflareButton, verifyParams);
        verifyCloudflareButton.setOnClickListener(v -> verifyCloudflareAccess());

        deployCloudflareButton = button("Host AgentDroid on Cloudflare");
        deployCloudflareButton.setTextSize(14);
        LinearLayout.LayoutParams deployParams = matchWrap();
        deployParams.topMargin = dp(10);
        hostingCard.addView(deployCloudflareButton, deployParams);
        deployCloudflareButton.setOnClickListener(v -> confirmCloudflareDeployment());

        Button cloudflareHelp = button("Cloudflare token permissions");
        cloudflareHelp.setTextColor(accent);
        cloudflareHelp.setBackground(roundRect(colorAccentSurface(), 12, colorAccentBorder()));
        cloudflareHelp.setTextSize(12);
        LinearLayout.LayoutParams helpParams = matchWrap();
        helpParams.topMargin = dp(6);
        hostingCard.addView(cloudflareHelp, helpParams);
        cloudflareHelp.setOnClickListener(v -> showCloudflareTokenGuide());

        cloudflareDeployStatus = text("Not hosted yet. Enter the custom hostname, Account ID and API token. Verify checks the active zone before any resources are created.");
        cloudflareDeployStatus.setTextColor(secondary);
        cloudflareDeployStatus.setTextSize(12);
        hostingCard.addView(cloudflareDeployStatus);

        LinearLayout aiAccessCard = card(root);
        aiAccessCard.addView(sectionHeading("AI WEBSITE ACCESS"));
        TextView aiAccessNote = text("This controls whether public AI assistants and search crawlers may fetch a website in your Cloudflare account. It does not approve a private AgentDroid session or connect an external requester to this phone. AgentDroid applies the change directly through Cloudflare while preserving AI model-training preferences.");
        aiAccessNote.setTextColor(secondary);
        aiAccessCard.addView(aiAccessNote);

        enableAiCrawlingButton = button("Enable AI crawling access");
        enableAiCrawlingButton.setTextSize(14);
        LinearLayout.LayoutParams aiAccessParams = matchWrap();
        aiAccessParams.topMargin = dp(8);
        aiAccessCard.addView(enableAiCrawlingButton, aiAccessParams);
        enableAiCrawlingButton.setOnClickListener(v -> requestAiCrawlingAccess());

        aiCrawlingStatus = text("Not enabled. Tap the button to select a Cloudflare root domain and review the changes before applying them.");
        aiCrawlingStatus.setTextColor(secondary);
        aiCrawlingStatus.setTextSize(12);
        aiAccessCard.addView(aiCrawlingStatus);

        Button aiAccessHelp = button("AI access token permissions");
        aiAccessHelp.setTextColor(accent);
        aiAccessHelp.setBackground(roundRect(colorAccentSurface(), 12, colorAccentBorder()));
        aiAccessHelp.setTextSize(12);
        LinearLayout.LayoutParams aiHelpParams = matchWrap();
        aiHelpParams.topMargin = dp(4);
        aiAccessCard.addView(aiAccessHelp, aiHelpParams);
        aiAccessHelp.setOnClickListener(v -> showCloudflareTokenGuide());

        LinearLayout serverCard = card(root);
        serverCard.addView(sectionHeading("WORKER CONNECTION"));
        serverCard.addView(label("Cloudflare Worker HTTPS URL"));
        baseUrl = field("https://agentdroid-signal.your-account.workers.dev",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        serverCard.addView(baseUrl, matchWrap());

        TextView serverNote = text("AgentDroid fills this with your selected custom-domain URL after hosting. You can also connect an existing Worker custom domain here. Previously used workers.dev URLs remain accepted for manual or legacy connections.");
        serverNote.setTextColor(secondary);
        serverNote.setTextSize(12);
        serverCard.addView(serverNote);

        testWorkerButton = button("Test Worker connection");
        testWorkerButton.setTextSize(13);
        LinearLayout.LayoutParams testParams = matchWrap();
        testParams.topMargin = dp(9);
        serverCard.addView(testWorkerButton, testParams);
        testWorkerButton.setOnClickListener(v -> testWorkerConnection());

        workerStatus = text("Not checked yet. Test the Worker URL to verify Cloudflare and D1 before pairing.");
        workerStatus.setTextColor(secondary);
        workerStatus.setTextSize(12);
        serverCard.addView(workerStatus);

        repairCloudflareButton = button("Repair Cloudflare hostname");
        repairCloudflareButton.setTextSize(13);
        repairCloudflareButton.setBackground(roundRect(colorAccentSurface(), 12, colorAccentBorder()));
        repairCloudflareButton.setTextColor(accent);
        LinearLayout.LayoutParams repairParams = matchWrap();
        repairParams.topMargin = dp(8);
        serverCard.addView(repairCloudflareButton, repairParams);
        repairCloudflareButton.setOnClickListener(v -> confirmCloudflareDomainRepair());

        Button setupGuide = button("How automatic setup works");
        setupGuide.setTextSize(13);
        setupGuide.setTextColor(accent);
        setupGuide.setBackground(roundRect(colorAccentSurface(), 12, colorAccentBorder()));
        LinearLayout.LayoutParams guideParams = matchWrap();
        guideParams.topMargin = dp(6);
        serverCard.addView(setupGuide, guideParams);
        setupGuide.setOnClickListener(v -> showCloudflareSetupGuide());

        LinearLayout codeCard = card(root);
        codeCard.addView(sectionHeading("12-DIGIT PRIVATE URL CODE"));
        codeCard.addView(label("12-digit code used in the private URL"));
        controlCode = field("12-digit code (hidden)", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        controlCode.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        controlCode.setSingleLine(true);
        codeCard.addView(controlCode, matchWrap());
        TextView codeNote = text("Saved encrypted on this phone. This code forms part of the private URL and only starts a connection request. It is not the Worker setup secret or the 20-digit approval code, and it does not grant AI access by itself.");
        codeNote.setTextColor(secondary);
        codeCard.addView(codeNote);

        Button generate = button("Generate new 12-digit code");
        generate.setBackground(roundRect(colorAccentSurface(), 12, colorAccentBorder()));
        generate.setTextColor(accent);
        LinearLayout.LayoutParams generateParams = matchWrap();
        generateParams.topMargin = dp(8);
        codeCard.addView(generate, generateParams);
        generate.setOnClickListener(v -> generateControlCode());

        LinearLayout setupCard = card(root);
        setupCard.addView(sectionHeading("WORKER PAIRING SECRET"));
        setupCard.addView(label("Cloudflare SETUP_CODE"));
        setupCode = field("Worker setup secret (24+ characters)",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        setupCode.setSingleLine(true);
        setupCode.setSaveEnabled(false);
        setupCard.addView(setupCode, matchWrap());
        setupNote = text("Used only to pair or intentionally re-pair this phone; a paired phone does not need it for routine AI approvals. It is never sent to the AI chat. AgentDroid saves the active secret encrypted on this device so it can be restored later. Cloudflare cannot reveal a secret that an older app version already discarded; a new hosting deployment creates a replacement.");

        setupNote.setTextColor(secondary);
        setupNote.setTextSize(12);
        setupCard.addView(setupNote);

        restoreSetupSecretButton = button("Restore saved secret");
        restoreSetupSecretButton.setTextColor(accent);
        restoreSetupSecretButton.setBackground(roundRect(colorAccentSurface(), 12, colorAccentBorder()));
        LinearLayout.LayoutParams restoreParams = matchWrap();
        restoreParams.topMargin = dp(8);
        setupCard.addView(restoreSetupSecretButton, restoreParams);
        restoreSetupSecretButton.setOnClickListener(v -> restoreSavedWorkerSetupSecret());

        LinearLayout setupActions = new LinearLayout(this);
        setupActions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams setupActionsParams = matchWrap();
        setupActionsParams.topMargin = dp(6);
        setupCard.addView(setupActions, setupActionsParams);
        toggleSetupSecretButton = button("Show");
        toggleSetupSecretButton.setTextColor(accent);
        toggleSetupSecretButton.setBackground(roundRect(colorAccentSurface(), 12, colorAccentBorder()));
        setupActions.addView(toggleSetupSecretButton, new LinearLayout.LayoutParams(0, dp(48), 1f));
        toggleSetupSecretButton.setOnClickListener(v -> toggleWorkerSetupSecretVisibility());
        copySetupSecretButton = button("Copy");
        copySetupSecretButton.setTextColor(accent);
        copySetupSecretButton.setBackground(roundRect(colorAccentSurface(), 12, colorAccentBorder()));
        LinearLayout.LayoutParams copySecretParams = new LinearLayout.LayoutParams(0, dp(48), 1f);
        copySecretParams.leftMargin = dp(8);
        setupActions.addView(copySetupSecretButton, copySecretParams);
        copySetupSecretButton.setOnClickListener(v -> copyWorkerSetupSecret());

        pairButton = button("Pair and activate private URL");
        pairButton.setTextSize(15);
        pairButton.setBackground(roundRect(accent, 13, accent));
        LinearLayout.LayoutParams pairParams = matchWrap();
        pairParams.topMargin = dp(12);
        setupCard.addView(pairButton, pairParams);
        pairButton.setOnClickListener(v -> pair());

        LinearLayout statusCard = card(root);
        statusCard.setBackground(roundRect(colorStatusSurface(), 12, colorStatusBorder()));
        status = text("Not paired yet.");
        status.setTextColor(colorStatusText());
        status.setTextSize(13);
        statusCard.addView(status);

        LinearLayout urlCard = card(root);
        urlCard.addView(sectionHeading("PRIVATE CONNECTION URL"));
        accessUrl = text("Private access URL is hidden. Use Copy private URL only when you need the link.");
        accessUrl.setTextColor(primary);
        accessUrl.setTextSize(13);
        accessUrl.setTextIsSelectable(false);
        accessUrl.setPadding(dp(12), dp(12), dp(12), dp(12));
        accessUrl.setBackground(roundRect(colorBackground(), 10, colorBorder()));
        urlCard.addView(accessUrl, matchWrap());

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actionsParams = matchWrap();
        actionsParams.topMargin = dp(10);
        urlCard.addView(actions, actionsParams);

        Button history = button("Connection history");
        history.setTextSize(12);
        history.setBackground(roundRect(colorAccentSurface(), 12, colorAccentBorder()));
        history.setTextColor(accent);
        actions.addView(history, new LinearLayout.LayoutParams(0, dp(50), 1f));
        history.setOnClickListener(v -> {
            try {
                startActivity(new android.content.Intent(this, SignalAccessActivity.class));
            } catch (RuntimeException error) {
                Toast.makeText(this, "Could not open connection history: "
                        + error.getClass().getSimpleName(), Toast.LENGTH_LONG).show();
            }
        });

        Button copy = button("Copy private URL");
        copy.setTextSize(12);
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, dp(50), 1f);
        copyParams.leftMargin = dp(8);
        actions.addView(copy, copyParams);
        copy.setOnClickListener(v -> copyAccessUrl());

        LinearLayout accessFlowCard = card(root);
        accessFlowCard.addView(sectionHeading("HOW PRIVATE AI ACCESS WORKS"));
        TextView accessFlow = text("1. Copy the Private Connection URL and open it in the AI chat you want to connect.\n\n"
                + "2. Keep AgentDroid on its main browser screen. A popup titled “Approve AI connection?” appears automatically when a request arrives.\n\n"
                + "3. Copy the 20-digit code from that AI chat into the popup on the main screen, then tap “Accept this AI”.");
        accessFlow.setTextColor(primary);
        accessFlow.setTextSize(13);
        accessFlow.setLineSpacing(dp(3), 1f);
        accessFlowCard.addView(accessFlow);
        TextView accessLimit = text("Approval lasts up to 12 hours and allows supported AgentDroid commands. It is not unrestricted Android control. Page inspection needs JavaScript enabled for that website. Different public IPs are reviewed oldest-first, one popup at a time. A newer request from the same public IP expires the previous pending code; shared Wi-Fi and VPN users may share one public IP. The AI website-crawling setting above is separate.");
        accessLimit.setTextColor(secondary);
        accessLimit.setTextSize(12);
        accessFlowCard.addView(accessLimit);

        LinearLayout securityCard = card(root);
        securityCard.setBackground(roundRect(colorWarningSurface(), 12, colorWarningBorder()));
        TextView securityTitle = sectionHeading("THREE DIFFERENT CODES");
        securityTitle.setTextColor(colorWarningTitle());
        securityCard.addView(securityTitle);
        TextView warning = text("12 digits = private URL request code.\nWorker SETUP_CODE = pairs this phone with your Cloudflare Worker.\n20 digits = one-time approval challenge, entered only in the popup on the main AgentDroid browser screen — never in Signal Settings.");
        warning.setTextColor(colorWarningText());
        warning.setTextSize(13);
        securityCard.addView(warning);

        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        SystemBarInsets.apply(this, scroll, background, 0, 0, 0, 0, !darkTheme);
    }

    private void addHeader(LinearLayout parent, String title, String eyebrow) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams headerParams = matchWrap();
        headerParams.bottomMargin = dp(18);
        parent.addView(header, headerParams);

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

        TextView overline = text(eyebrow);
        overline.setTextColor(colorAccent());
        overline.setTextSize(10);
        overline.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleBlock.addView(overline);

        TextView heading = text(title);
        heading.setTextColor(colorTextPrimary());
        heading.setTextSize(22);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleBlock.addView(heading);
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

    private TextView sectionHeading(String value) {
        TextView heading = text(value);
        heading.setTextColor(colorMuted());
        heading.setTextSize(10);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setPadding(0, 0, 0, dp(8));
        return heading;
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

    private void loadSavedValues() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        baseUrl.setText(prefs.getString("signal_bridge_url", ""));
        cloudflareCustomHostname.setText(prefs.getString("signal_cloudflare_custom_hostname", ""));
        try {
            String savedSetupSecret = BridgeCredentialStore.readWorkerSetupSecret(this);
            if (!savedSetupSecret.isEmpty()) {
                setupCode.setText(savedSetupSecret);
                setupNote.setText("Current Worker SETUP_CODE restored from encrypted on-device storage. It remains available after pairing; a future Worker deployment will replace it with a new secret.");
            }
        } catch (Exception setupSecretError) {
            setupNote.setText("The saved Worker setup secret could not be decrypted. Re-enter the current SETUP_CODE from your deployment record.");
            setupNote.setTextColor(colorError());
        }
        String base = SignalBridgeClient.normalizeBaseUrl(baseUrl.getText().toString());
        if (base != null) accessUrl.setText("Private access URL is hidden. Use Copy private URL only when you need the link.");
        try {
            String savedAccountId = BridgeCredentialStore.readCloudflareAccountId(this);
            String savedApiToken = BridgeCredentialStore.readCloudflareApiToken(this);
            setCloudflareCredentialState(true, !savedAccountId.isEmpty(), !savedAccountId.isEmpty());
            setCloudflareCredentialState(false, !savedApiToken.isEmpty(), !savedApiToken.isEmpty());
            if (!savedAccountId.isEmpty() && !savedApiToken.isEmpty()) {
                cloudflareDeployStatus.setText("Saved Cloudflare account and verified API token restored from encrypted on-device settings. Verify access again if the token may have changed, or continue to hosting.");
            }
        } catch (Exception credentialError) {
            cloudflareDeployStatus.setText("Could not restore encrypted Cloudflare settings. Re-enter the Account ID and API token, then verify access again.");
            cloudflareDeployStatus.setTextColor(colorError());
        }
        try {
            if (BridgeCredentialStore.hasControlCode(this)) {
                status.setText(BridgeCredentialStore.hasDeviceToken(this)
                        ? "PAIRED · Private URL code and device credential are stored encrypted on this phone."
                        : "A private control code is stored encrypted. Generate or enter a code to pair this phone.");
                if (workerStatus != null) workerStatus.setText("Saved Worker URL found. Test the connection to check its deployment and D1 database.");
            }
        } catch (Exception e) {
            status.setText("Could not read encrypted bridge credentials. Re-enter the control code and pair this device again.");
        }
    }

    private LinearLayout credentialInputRow(EditText input, boolean accountField) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(input, new LinearLayout.LayoutParams(0, dp(52), 1f));

        ImageButton unlock = new ImageButton(this);
        unlock.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        unlock.setPadding(dp(12), dp(12), dp(12), dp(12));
        unlock.setBackground(roundRect(colorAccentSurface(), 11, colorAccentBorder()));
        unlock.setColorFilter(colorAccent());
        unlock.setImageResource(R.drawable.ic_lock_open);
        LinearLayout.LayoutParams unlockParams = new LinearLayout.LayoutParams(dp(52), dp(52));
        unlockParams.leftMargin = dp(8);
        row.addView(unlock, unlockParams);
        if (accountField) {
            cloudflareAccountUnlockButton = unlock;
        } else {
            cloudflareTokenUnlockButton = unlock;
        }
        unlock.setOnClickListener(v -> toggleCloudflareCredential(accountField));
        return row;
    }

    private void toggleCloudflareCredential(boolean accountField) {
        boolean hasSaved = accountField
                ? hasSavedCloudflareAccountId : hasSavedCloudflareApiToken;
        if (!hasSaved) return;
        if (accountField) {
            cloudflareAccountIdLocked = !cloudflareAccountIdLocked;
            setCloudflareCredentialState(true, true, cloudflareAccountIdLocked);
            if (!cloudflareAccountIdLocked) cloudflareAccountId.requestFocus();
        } else {
            cloudflareApiTokenLocked = !cloudflareApiTokenLocked;
            setCloudflareCredentialState(false, true, cloudflareApiTokenLocked);
            if (!cloudflareApiTokenLocked) cloudflareApiToken.requestFocus();
        }
    }

    private void unlockCloudflareCredential(boolean accountField) {
        if (accountField) {
            if (hasSavedCloudflareAccountId && cloudflareAccountIdLocked) {
                cloudflareAccountIdLocked = false;
                setCloudflareCredentialState(true, true, false);
            }
            cloudflareAccountId.requestFocus();
        } else {
            if (hasSavedCloudflareApiToken && cloudflareApiTokenLocked) {
                cloudflareApiTokenLocked = false;
                setCloudflareCredentialState(false, true, false);
            }
            cloudflareApiToken.requestFocus();
        }
    }

    private void setCloudflareCredentialState(boolean accountField, boolean hasSaved,
                                               boolean locked) {
        EditText input = accountField ? cloudflareAccountId : cloudflareApiToken;
        ImageButton unlock = accountField
                ? cloudflareAccountUnlockButton : cloudflareTokenUnlockButton;
        if (input == null) return;
        if (accountField) {
            hasSavedCloudflareAccountId = hasSaved;
            cloudflareAccountIdLocked = hasSaved && locked;
        } else {
            hasSavedCloudflareApiToken = hasSaved;
            cloudflareApiTokenLocked = hasSaved && locked;
        }
        boolean isLocked = hasSaved && locked;
        input.setText("");
        input.setFocusable(!isLocked);
        input.setFocusableInTouchMode(!isLocked);
        input.setCursorVisible(!isLocked);
        input.setLongClickable(!isLocked);
        input.setHint(isLocked
                ? (accountField ? "SAVED ACCOUNT ID · tap unlock to replace"
                        : "SAVED API TOKEN · tap unlock to replace")
                : (accountField ? "Enter Account ID (blank keeps saved value)"
                        : "Enter API token (blank keeps saved value)"));
        input.setAlpha(isLocked ? 0.88f : 1f);
        if (unlock != null) {
            unlock.setEnabled(hasSaved);
            unlock.setImageResource(isLocked
                    ? R.drawable.ic_lock_closed : R.drawable.ic_lock_open);
            unlock.setContentDescription(isLocked
                    ? (accountField ? "Unlock saved Cloudflare Account ID for replacement"
                            : "Unlock saved Cloudflare API token for replacement")
                    : (accountField ? "Clear replacement and lock saved Cloudflare Account ID"
                            : "Clear replacement and lock saved Cloudflare API token"));
        }
    }

    private String cloudflareCredentialValue(boolean accountField) throws Exception {
        EditText input = accountField ? cloudflareAccountId : cloudflareApiToken;
        String entered = input.getText().toString().trim();
        if (!entered.isEmpty()) return entered;
        return accountField ? BridgeCredentialStore.readCloudflareAccountId(this)
                : BridgeCredentialStore.readCloudflareApiToken(this);
    }

    private void installPersistenceListeners() {
        baseUrl.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable editable) {
                String base = SignalBridgeClient.normalizeBaseUrl(editable.toString());
                if (base == null) {
                    if (workerStatus != null) {
                        workerStatus.setText("Enter the full HTTPS workers.dev address, then test it.");
                        workerStatus.setTextColor(colorTextSecondary());
                    }
                    return;
                }
                SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
                String previousBase = prefs.getString("signal_bridge_url", "");
                if (!base.equals(previousBase)) {
                    try { BridgeCredentialStore.saveDeviceToken(SignalSettingsActivity.this, ""); }
                    catch (Exception e) {
                        status.setText("Could not clear the previous server pairing: " + e.getMessage());
                        return;
                    }
                    status.setText("Server address changed. Pair this device with the new Worker URL.");
                    if (workerStatus != null) {
                        workerStatus.setText("Address changed. Test this Worker before pairing.");
                        workerStatus.setTextColor(colorTextSecondary());
                    }
                }
                prefs.edit().putString("signal_bridge_url", base).apply();
                updatePrivateUrlNotice(base);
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
                    updatePrivateUrlNotice(base);
                    status.setText("12-digit URL code saved encrypted on this phone. Pair to activate it.");
                } catch (Exception e) {
                    status.setText("Could not securely save the URL code: " + e.getMessage());
                }
            }
        });
    }

    private void updatePrivateUrlNotice(String normalizedBase) {
        if (normalizedBase == null) return;
        accessUrl.setText("Private access URL is hidden. Use Copy private URL only when you need the link.");
    }

    private static boolean isControlCode(String value) {
        if (value == null || value.length() != 12) return false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < '0' || ch > '9') return false;
        }
        return true;
    }

    private void restoreSavedWorkerSetupSecret() {
        try {
            String saved = BridgeCredentialStore.readWorkerSetupSecret(this);
            if (saved.isEmpty()) {
                setupNote.setText("No encrypted Worker setup secret is saved on this phone yet. Enter the current SETUP_CODE from your Cloudflare deployment.");
                setupNote.setTextColor(colorWarningTitle());
                return;
            }
            setupCode.setText(saved);
            setupNote.setText("Current Worker SETUP_CODE restored from encrypted on-device storage.");
            setupNote.setTextColor(colorAccent());
            Toast.makeText(this, "Saved Worker setup secret restored.", Toast.LENGTH_SHORT).show();
        } catch (Exception error) {
            setupNote.setText("Could not restore the encrypted Worker setup secret: " + safeError(error));
            setupNote.setTextColor(colorError());
        }
    }

    private void toggleWorkerSetupSecretVisibility() {
        setupSecretVisible = !setupSecretVisible;
        int selection = Math.max(0, setupCode.getSelectionStart());
        setupCode.setInputType(InputType.TYPE_CLASS_TEXT
                | (setupSecretVisible ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                : InputType.TYPE_TEXT_VARIATION_PASSWORD));
        setupCode.setSelection(Math.min(selection, setupCode.length()));
        toggleSetupSecretButton.setText(setupSecretVisible ? "Hide" : "Show");
    }

    private void copyWorkerSetupSecret() {
        String value = setupCode.getText().toString().trim();
        if (value.isEmpty()) {
            restoreSavedWorkerSetupSecret();
            value = setupCode.getText().toString().trim();
        }
        if (value.length() < 24) {
            Toast.makeText(this, "No Worker setup secret is available to copy.", Toast.LENGTH_LONG).show();
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            Toast.makeText(this, "Clipboard is unavailable.", Toast.LENGTH_SHORT).show();
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("AgentDroid Worker SETUP_CODE", value));
        Toast.makeText(this, "Worker setup secret copied. Treat it as a password.", Toast.LENGTH_LONG).show();
    }

    private void generateControlCode() {
        controlCode.setText(createControlCode());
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
            BridgeCredentialStore.saveWorkerSetupSecret(this, setup);
            BridgeCredentialStore.saveControlCode(this, code);
            boolean urlSaved = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString("signal_bridge_url", base).commit();
            if (!urlSaved) throw new IllegalStateException("Could not save the Signal server address.");
            updatePrivateUrlNotice(base);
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
        if (testWorkerButton != null) testWorkerButton.setEnabled(false);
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
                    if (testWorkerButton != null) testWorkerButton.setEnabled(true);
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .remove("signal_ai_session_expires_at").apply();
                    setupNote.setText("Worker SETUP_CODE is saved encrypted on this phone and can be restored here whenever you need to re-pair.");
                    accessUrl.setText("Private access URL is hidden. Use Copy private URL only when you need the link.");
                    status.setText("PAIRED · 12-digit URL code · " + SignalBridgeClient.getLastProtocolLabel()
                            + " transport · device token encrypted on this phone. All previous sessions have been invalidated.");
                    Toast.makeText(this, "Signal Bridge paired. A 20-digit approval is required for each new AI session.", Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    pairButton.setEnabled(true);
                    if (testWorkerButton != null) testWorkerButton.setEnabled(true);
                    status.setText("Pairing failed: " + e.getMessage());
                });
            }
        });
    }

    private void testWorkerConnection() {
        String base = SignalBridgeClient.normalizeBaseUrl(baseUrl.getText().toString());
        if (base == null) {
            baseUrl.setError("Enter the HTTPS URL Cloudflare gave you after deployment.");
            return;
        }
        testWorkerButton.setEnabled(false);
        workerStatus.setText("Checking the Worker and its D1 database…");
        workerStatus.setTextColor(colorTextSecondary());
        executor.execute(() -> {
            try {
                JSONObject response = SignalBridgeClient.checkHealth(base);
                String database = response.optString("database", "unknown");
                String schema = response.optString("schema", "unknown");
                String secret = response.optString("pairing_secret", "unknown");
                String message;
                int color;
                if ("ready".equals(database) && "ready".equals(schema)
                        && "configured".equals(secret)) {
                    message = "CONNECTED · Worker online · D1 ready · pairing secret configured · DNS: "
                            + SignalBridgeClient.getLastDnsResolverLabel() + ".";
                    color = colorSuccess();
                } else if ("ready".equals(database) && "ready".equals(schema) && "missing".equals(secret)) {
                    message = "Worker and D1 are online, but SETUP_CODE is missing. Run: npx wrangler secret put SETUP_CODE";
                    color = colorWarningTitle();
                } else if ("incomplete".equals(schema)) {
                    message = "D1 is reachable, but one or more migrations are missing. Run: npx wrangler d1 migrations apply agentdroid-signal --remote";
                    color = colorError();
                } else if ("unavailable".equals(database)) {
                    message = "Worker is deployed, but D1 is unavailable. Check the database ID, DB binding and migrations.";
                    color = colorError();
                } else {
                    message = "The URL responded, but this is not the AgentDroid Signal Worker health endpoint.";
                    color = colorError();
                }
                final String result = message;
                final int resultColor = color;
                runOnUiThread(() -> {
                    testWorkerButton.setEnabled(true);
                    workerStatus.setText(result);
                    workerStatus.setTextColor(resultColor);
                });
            } catch (Exception error) {
                final String message = SignalBridgeClient.isDnsResolutionFailure(error)
                        ? "DNS UNAVAILABLE · Android's resolver and Cloudflare's secure DNS-over-HTTPS fallback could not resolve "
                                + base.substring("https://".length())
                                + ". The request did not reach the Worker or D1. Use Repair Cloudflare hostname to reassert the Custom Domain attachment."
                        : "NOT CONNECTED · " + safeError(error)
                                + " Check the custom-domain HTTPS URL and Worker health endpoint.";
                runOnUiThread(() -> {
                    testWorkerButton.setEnabled(true);
                    workerStatus.setText(message);
                    workerStatus.setTextColor(colorError());
                });
            }
        });
    }

    private void confirmCloudflareDomainRepair() {
        final String account;
        final String token;
        final String workerName;
        final String hostname;
        try {
            account = cloudflareCredentialValue(true);
            token = cloudflareCredentialValue(false);
            workerName = BridgeCredentialStore.readCloudflareWorkerName(this);
            hostname = CloudflareProvisioner.normalizeCustomHostname(
                    cloudflareCustomHostname.getText().toString());
        } catch (Exception error) {
            workerStatus.setText("Cannot prepare Cloudflare repair: " + safeError(error));
            workerStatus.setTextColor(colorError());
            return;
        }

        if (!account.matches("(?i)[a-f0-9]{32}") || token.length() < 20
                || workerName == null || workerName.isEmpty()) {
            workerStatus.setText("Cloudflare repair needs the saved encrypted Account ID, API token and AgentDroid Worker name. Verify Cloudflare access first.");
            workerStatus.setTextColor(colorError());
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Repair Cloudflare hostname?")
                .setMessage("AgentDroid will verify the active zone and reassert only " + hostname
                        + " on the saved AgentDroid Worker '" + workerName + "' through Cloudflare's Custom Domains API. "
                        + "If another Worker currently owns this hostname, Cloudflare will move only this hostname. "
                        + "The previous Worker script and its data will be kept. This repair does not upload or delete a Worker script, change D1 or its rows, or modify any workers.dev route. Continue only if you authorize this hostname routing repair.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Repair hostname", (dialog, which) ->
                        repairCloudflareDomain(account, token, workerName, hostname))
                .show();
    }

    private void repairCloudflareDomain(String account, String token, String workerName, String hostname) {
        repairCloudflareButton.setEnabled(false);
        testWorkerButton.setEnabled(false);
        workerStatus.setText("Checking Cloudflare's active zone and repairing the existing hostname attachment…");
        workerStatus.setTextColor(colorTextSecondary());
        cloudflareDeployStatus.setText("REPAIRING HOSTNAME · No Worker script or D1 migration will be run.");
        cloudflareDeployStatus.setTextColor(colorTextSecondary());

        executor.execute(() -> {
            boolean attachmentReconfirmed = false;
            try {
                String repairResult = CloudflareProvisioner.repairCustomDomain(account, token,
                        workerName, hostname, message -> runOnUiThread(() -> {
                            if (cloudflareDeployStatus != null) cloudflareDeployStatus.setText(message);
                        }));
                attachmentReconfirmed = true;

                String repairedBase = "https://" + hostname;
                JSONObject health = SignalBridgeClient.checkHealth(repairedBase);
                CloudflareProvisioner.requireReadyHealth(health);
                final int httpStatus = health.optInt("http_status", 200);
                final String resolver = SignalBridgeClient.getLastDnsResolverLabel();

                runOnUiThread(() -> {
                    baseUrl.setText(repairedBase);
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString("signal_bridge_url", repairedBase)
                            .putString("signal_cloudflare_custom_hostname", hostname)
                            .apply();
                    workerStatus.setText("CONNECTED · Worker ready · D1 ready · DNS: " + resolver);
                    workerStatus.setTextColor(colorSuccess());
                    cloudflareDeployStatus.setText("HOSTNAME REPAIRED · " + repairResult
                            + "\nFinal GET " + repairedBase + "/api/health returned HTTP " + httpStatus + " (ready).");
                    cloudflareDeployStatus.setTextColor(colorSuccess());
                });
            } catch (Exception error) {
                final boolean bindingIsConfirmed = attachmentReconfirmed;
                final String detail = safeError(error);
                final boolean dnsFailure = SignalBridgeClient.isDnsResolutionFailure(error);
                runOnUiThread(() -> {
                    if (bindingIsConfirmed) {
                        workerStatus.setText(dnsFailure
                                ? "HOSTED · Cloudflare confirms the Worker attachment, but public DNS still has no usable address."
                                : "HOSTED · Cloudflare confirms the Worker attachment, but the health endpoint is not ready.");
                        workerStatus.setTextColor(colorWarningTitle());
                        cloudflareDeployStatus.setText("CUSTOM-DOMAIN ATTACHMENT RECONFIRMED · The Worker script and D1 were not recreated. "
                                + "The final GET https://" + hostname + "/api/health still failed: " + detail
                                + (dnsFailure ? " Check the exact hostname's DNS record and the active zone's nameserver delegation." : ""));
                    } else {
                        workerStatus.setText("CLOUDFLARE DOMAIN REPAIR FAILED · " + detail);
                        workerStatus.setTextColor(colorError());
                        cloudflareDeployStatus.setText("Repair stopped without deleting or recreating the existing Worker script or D1 database: " + detail);
                    }
                    cloudflareDeployStatus.setTextColor(bindingIsConfirmed ? colorWarningTitle() : colorError());
                });
            } finally {
                runOnUiThread(() -> {
                    repairCloudflareButton.setEnabled(true);
                    testWorkerButton.setEnabled(true);
                });
            }
        });
    }

    private String safeError(Exception error) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) return error.getClass().getSimpleName();
        return message.length() > 180 ? message.substring(0, 177) + "…" : message;
    }

    private void showCloudflareSetupGuide() {
        String guide = "AgentDroid automatic hosting requires a custom hostname inside an active Cloudflare Websites zone. You do not need a separate computer or Wrangler installation.\n\n"
                + "ONE-TIME ACCOUNT ACCESS\n"
                + "1. Add and activate your website root domain in Cloudflare Websites.\n"
                + "2. Create an API Token scoped to that account with Account: D1 Write, Account: Workers Scripts Write and Zone: Zone Read. Do not use your Global API Key.\n"
                + "3. Choose the Worker subdomain inside that root zone, such as agent.toptstudio.xyz under toptstudio.xyz, and copy the 32-character Account ID. You do not need to create the subdomain DNS record yourself.\n\n"
                + "AUTOMATIC SETUP ON THIS PHONE\n"
                + "1. Enter the custom hostname, Account ID and API Token in Automatic Cloud Hosting.\n"
                + "2. Optionally tap Verify Cloudflare access. This is read-only; the Host button also verifies access automatically.\n"
                + "3. Tap Host AgentDroid on Cloudflare and confirm. AgentDroid creates or reuses its D1 database, applies only missing migrations, generates a SETUP_CODE, updates its Worker script in place and reasserts the custom-domain attachment. It does not delete the hostname binding or Worker script during updates. If a different Worker currently owns the hostname, AgentDroid uses Cloudflare's override_existing_origin API option after confirmation; the previous Worker script and its data remain intact. The final readiness gate is one GET to https://<hostname>/api/health. If Android's resolver fails, AgentDroid retries hostname lookup securely through Cloudflare DNS-over-HTTPS before reporting failure. The Repair Cloudflare hostname button can reassert the attachment without uploading a Worker or changing D1.\n\n"
                + "The API token is used directly with Cloudflare over HTTPS. After successful verification, the Account ID and token are saved in encrypted on-device storage backed by Android Keystore, not as plain app preferences and never in the Worker. The token field is cleared when hosting starts to reduce on-screen exposure; the encrypted setting remains available when you reopen this screen. AgentDroid also saves the active Worker SETUP_CODE encrypted on this phone and keeps it available after pairing. Cloudflare does not reveal an existing secret value through its API, so a secret cleared by an older app build cannot be recovered unless you already kept a copy; a future hosting deployment creates and stores a replacement. The app generates and installs SETUP_CODE itself; you do not need to run openssl or wrangler secret put.\n\n"
                + "Cloudflare creates the DNS record and HTTPS certificate for your custom hostname. Browser Run - Edit is not required because the Worker uses the BROWSER binding. Keep AgentDroid open until deployment and pairing report success. A separate workers.dev test address can be enabled manually in Cloudflare if you need one.";

        new AlertDialog.Builder(this)
                .setTitle("Automatic Cloudflare setup")
                .setMessage(guide)
                .setNeutralButton("Open Cloudflare API Tokens", (dialog, which) -> {
                    try {
                        startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://dash.cloudflare.com/profile/api-tokens")));
                    } catch (RuntimeException error) {
                        Toast.makeText(this, "Could not open the Cloudflare dashboard.", Toast.LENGTH_LONG).show();
                    }
                })
                .setPositiveButton("Close", null)
                .show();
    }

    private void verifyCloudflareAccess() {
        final String account;
        final String token;
        final String hostname;
        try {
            account = cloudflareCredentialValue(true);
            token = cloudflareCredentialValue(false);
            hostname = CloudflareProvisioner.normalizeCustomHostname(cloudflareCustomHostname.getText().toString());
            cloudflareCustomHostname.setText(hostname);
        } catch (Exception error) {
            cloudflareDeployStatus.setText("Enter a valid custom hostname in an active Cloudflare website zone, Account ID and API token. " + safeError(error));
            cloudflareDeployStatus.setTextColor(colorError());
            cloudflareCustomHostname.setError("Enter a custom hostname such as signal.example.com.");
            return;
        }
        if (!account.matches("(?i)[a-f0-9]{32}")) {
            unlockCloudflareCredential(true);
            cloudflareAccountId.setError("Enter the 32-character Cloudflare Account ID.");
            return;
        }
        if (token.length() < 20) {
            unlockCloudflareCredential(false);
            cloudflareApiToken.setError("Paste a complete Cloudflare API token.");
            return;
        }

        verifyCloudflareButton.setEnabled(false);
        deployCloudflareButton.setEnabled(false);
        cloudflareDeployStatus.setText("Checking the Cloudflare token, account, D1 and custom-domain zone…");
        cloudflareDeployStatus.setTextColor(colorTextSecondary());

        executor.execute(() -> {
            try {
                CloudflareProvisioner.verifyAccess(account, token, hostname, message ->
                        runOnUiThread(() -> cloudflareDeployStatus.setText(message)));
                try {
                    BridgeCredentialStore.saveCloudflareCredentials(this, account, token);
                } catch (Exception storageError) {
                    String detail = safeError(storageError);
                    runOnUiThread(() -> {
                        cloudflareDeployStatus.setText("ACCESS VERIFIED · BUT SETTINGS WERE NOT SAVED. Cloudflare accepted the credentials, but AgentDroid could not encrypt them on this phone: " + detail);
                        cloudflareDeployStatus.setTextColor(colorError());
                    });
                    return;
                }
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString("signal_cloudflare_custom_hostname", hostname).apply();
                runOnUiThread(() -> {
                    setCloudflareCredentialState(true, true, true);
                    setCloudflareCredentialState(false, true, true);
                    if (repairCloudflareButton != null) repairCloudflareButton.setEnabled(true);
                    cloudflareDeployStatus.setText("ACCESS VERIFIED AND SAVED · The token is active, D1 is accessible, and "
                            + hostname + " belongs to an active zone in this account. Credentials remain encrypted on this phone.");
                    cloudflareDeployStatus.setTextColor(colorAccent());
                });
            } catch (Exception error) {
                String detail = safeError(error);
                runOnUiThread(() -> {
                    cloudflareDeployStatus.setText("ACCESS CHECK FAILED · " + detail
                            + "\nNo Cloudflare resources were created or changed.");
                    cloudflareDeployStatus.setTextColor(colorError());
                });
            } finally {
                runOnUiThread(() -> {
                    verifyCloudflareButton.setEnabled(true);
                    deployCloudflareButton.setEnabled(true);
                });
            }
        });
    }

    private void confirmCloudflareDeployment() {
        final String account;
        final String token;
        final String hostname;
        try {
            account = cloudflareCredentialValue(true);
            token = cloudflareCredentialValue(false);
            hostname = CloudflareProvisioner.normalizeCustomHostname(cloudflareCustomHostname.getText().toString());
            cloudflareCustomHostname.setText(hostname);
        } catch (Exception error) {
            cloudflareDeployStatus.setText("Enter a valid custom hostname in an active Cloudflare website zone, Account ID and API token. " + safeError(error));
            cloudflareDeployStatus.setTextColor(colorError());
            cloudflareCustomHostname.setError("Enter a custom hostname such as signal.example.com.");
            return;
        }
        if (!account.matches("(?i)[a-f0-9]{32}")) {
            unlockCloudflareCredential(true);
            cloudflareAccountId.setError("Enter the 32-character Cloudflare Account ID.");
            return;
        }
        if (token.length() < 20) {
            unlockCloudflareCredential(false);
            cloudflareApiToken.setError("Paste a scoped Cloudflare API token.");
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Host on your custom domain?")
                .setMessage("AgentDroid will create or reuse its D1 database, rebuild its generated Signal Worker and attach "
                        + hostname + " as the custom domain. If this hostname is currently attached to another Worker (for example, 'agent'), AgentDroid will detach only this hostname from that Worker and move it to the AgentDroid Worker. The old Worker script and its data will not be deleted, but it will stop receiving requests on this hostname. Continue only if you authorize this hostname transfer. Cloudflare will create/manage the DNS record and HTTPS certificate. AgentDroid will not modify any workers.dev route.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (dialog, which) -> deployToCloudflare(account, token, hostname))
                .show();
    }

    private void showCloudflareTokenGuide() {
        String guide = "Create a scoped Cloudflare API Token (not a Global API Key) for the account that will host AgentDroid. Select only the account and zones that AgentDroid should manage.\n\n"
                + "REQUIRED FOR AUTOMATIC CUSTOM-DOMAIN HOSTING (ACCOUNT TOKEN)\n"
                + "• Account: D1 Edit (API reference name: D1 Write)\n"
                + "• Account: Workers Scripts Edit (API reference name: Workers Scripts Write)\n"
                + "• Zone: Zone Read\n\n"
                + "OPTIONAL — REQUIRED ONLY FOR THE AI WEBSITE ACCESS BUTTON\n"
                + "• Zone: Bot Management Read\n"
                + "• Zone: Bot Management Edit (API reference name: Bot Management Write)\n\n"
                + "Select the Cloudflare account that owns AgentDroid's D1 database and Worker. Zone Read must include the root website zone, toptstudio.xyz. The AI access permissions must also include that root zone. The custom-hosting flow needs no DNS Write or Workers Routes Write permission: Cloudflare provisions the custom-domain DNS record and HTTPS certificate. AgentDroid leaves workers.dev untouched.\n\n"
                + "Browser Run - Edit is not required. AgentDroid uploads a Worker with the BROWSER binding, and that Worker uses the binding at runtime instead of calling the Browser Run REST API directly.\n\n"
                + "Copy the 32-character Account ID from the Cloudflare account overview. For hosting enter agent.toptstudio.xyz. For AI Website Access enter the ROOT zone toptstudio.xyz (not agent.toptstudio.xyz); the AI setting applies to the Cloudflare website zone, not the Worker subdomain. Enter the Account ID and complete token, then tap Verify Cloudflare access. If Cloudflare returns HTTP 403, AgentDroid displays the exact API operation that was denied.\\n\\n"
                + "The token is sent directly to api.cloudflare.com over HTTPS. After successful verification, the Account ID and token are encrypted on this phone using Android Keystore-backed AES-GCM; they are not stored as plaintext preferences and are never uploaded to your Worker. Revoke the token in Cloudflare whenever you want to invalidate the app's access.";

        new AlertDialog.Builder(this)
                .setTitle("Cloudflare API access")
                .setMessage(guide)
                .setNeutralButton("Open API token page", (dialog, which) -> {
                    try {
                        startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://dash.cloudflare.com/profile/api-tokens")));
                    } catch (RuntimeException error) {
                        Toast.makeText(this, "Could not open the Cloudflare dashboard.", Toast.LENGTH_LONG).show();
                    }
                })
                .setPositiveButton("Close", null)
                .show();
    }


    private void requestAiCrawlingAccess() {
        final String token;
        final String account;
        try {
            token = cloudflareCredentialValue(false);
            account = cloudflareCredentialValue(true);
        } catch (Exception error) {
            aiCrawlingStatus.setText("Could not read the saved Cloudflare API token. Unlock the token field and enter it again.");
            aiCrawlingStatus.setTextColor(colorError());
            return;
        }
        if (token.length() < 20) {
            unlockCloudflareCredential(false);
            cloudflareApiToken.setError("Enter a Cloudflare API token with Zone Read and Bot Management Read/Write permissions.");
            aiCrawlingStatus.setText("Add the optional zone permissions in Cloudflare, then save the updated token here.");
            aiCrawlingStatus.setTextColor(colorWarningTitle());
            return;
        }

        EditText domainInput = field("example.com", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        domainInput.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Choose a Cloudflare website")
                .setMessage("Enter the ROOT domain shown in your Cloudflare Websites list. For AgentDroid on agent.toptstudio.xyz, enter toptstudio.xyz here — not agent.toptstudio.xyz. You can also paste the root domain's HTTPS URL. AgentDroid workers.dev addresses cannot be configured here.")
                .setView(domainInput)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (dialog, which) -> {
                    String domain = domainInput.getText().toString().trim();
                    if (domain.isEmpty()) {
                        domainInput.setError("Enter your Cloudflare root domain.");
                        return;
                    }
                    confirmAiCrawlingAccess(domain, account, token);
                })
                .show();
    }

    private void confirmAiCrawlingAccess(String domain, String account, String token) {
        new AlertDialog.Builder(this)
                .setTitle("Allow AI crawling for this website?")
                .setMessage("AgentDroid will update the Cloudflare settings for " + domain + " only. It will allow AI assistants and personal agents (including supported OpenAI, Anthropic and Google agents) and AI search crawlers. It will turn off Cloudflare's AI crawler link-maze protection and enable Cloudflare-managed robots.txt preference sync for this zone. The site's existing AI model-training choice will be kept unchanged and included in the managed preferences. Other bot protections and existing custom security rules will be preserved. Other Cloudflare rules, login requirements and website restrictions can still block access. Continue only for a domain you control.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Allow AI crawling", (dialog, which) ->
                        applyAiCrawlingAccess(domain, account, token))
                .show();
    }

    private void applyAiCrawlingAccess(String domain, String account, String token) {
        enableAiCrawlingButton.setEnabled(false);
        aiCrawlingStatus.setText("Connecting to Cloudflare and checking the selected website…");
        aiCrawlingStatus.setTextColor(colorTextSecondary());
        executor.execute(() -> {
            try {
                String result = CloudflareProvisioner.enableAiCrawling(domain, token,
                        message -> runOnUiThread(() -> {
                            if (aiCrawlingStatus != null) {
                                aiCrawlingStatus.setText(message);
                                aiCrawlingStatus.setTextColor(colorTextSecondary());
                            }
                        }));
                String storageNote = "";
                if (account != null && account.matches("(?i)[a-f0-9]{32}")) {
                    try {
                        BridgeCredentialStore.saveCloudflareCredentials(this, account, token);
                        runOnUiThread(() -> {
                            setCloudflareCredentialState(true, true, true);
                            setCloudflareCredentialState(false, true, true);
                        });
                    } catch (Exception storageError) {
                        storageNote = " The Cloudflare update succeeded, but the token could not be refreshed in encrypted storage.";
                    }
                }
                final boolean storageFailed = !storageNote.isEmpty();
                final String success = result + storageNote
                        + " This is a zone-level preference; it does not guarantee every website will permit automated access.";
                runOnUiThread(() -> {
                    aiCrawlingStatus.setText(success);
                    aiCrawlingStatus.setTextColor(storageFailed ? colorWarningTitle() : colorSuccess());
                    Toast.makeText(this, "Cloudflare AI access settings updated for " + domain + ".", Toast.LENGTH_LONG).show();
                });
            } catch (Exception error) {
                String detail = safeError(error);
                final String message = "AI access was not confirmed for " + domain + ": " + detail
                        + (detail.contains("HTTP 403") || detail.contains("Bot Management")
                        ? "\nRequired token permissions: Zone Read, Bot Management Read and Bot Management Write, scoped to this zone."
                        : "");
                runOnUiThread(() -> {
                    aiCrawlingStatus.setText(message);
                    aiCrawlingStatus.setTextColor(colorError());
                });
            } finally {
                runOnUiThread(() -> enableAiCrawlingButton.setEnabled(true));
            }
        });
    }

    private void deployToCloudflare(String account, String token, String hostname) {
        try {
            BridgeCredentialStore.saveCloudflareCredentials(this, account, token);
            setCloudflareCredentialState(true, true, true);
            setCloudflareCredentialState(false, true, true);
            if (repairCloudflareButton != null) repairCloudflareButton.setEnabled(true);
        } catch (Exception storageError) {
            cloudflareDeployStatus.setText("Could not securely save Cloudflare credentials on this phone: "
                    + safeError(storageError));
            cloudflareDeployStatus.setTextColor(colorError());
            return;
        }
        String code = controlCode.getText().toString().trim();
        if (!isControlCode(code)) {
            try {
                code = BridgeCredentialStore.readControlCode(this);
            } catch (Exception ignored) { }
        }
        if (!isControlCode(code)) {
            code = createControlCode();
            controlCode.setText(code);
        }
        final String control = code;
        final String apiToken = token;
        final String customHostname = hostname;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        final String chosenWorkerName;
        try {
            String workerName = BridgeCredentialStore.readCloudflareWorkerName(this);
            if (workerName.isEmpty()) {
                String legacyWorkerName = prefs.getString("signal_cloudflare_worker_name", "");
                if (!legacyWorkerName.isEmpty()) {
                    workerName = legacyWorkerName;
                    BridgeCredentialStore.saveCloudflareWorkerName(this, workerName);
                }
            }
            if (workerName.isEmpty()) {
                workerName = CloudflareProvisioner.newWorkerName();
                BridgeCredentialStore.saveCloudflareWorkerName(this, workerName);
            }
            chosenWorkerName = workerName;
            prefs.edit().remove("signal_cloudflare_worker_name").apply();
        } catch (Exception storageError) {
            cloudflareDeployStatus.setText("Could not prepare encrypted Cloudflare deployment settings: "
                    + storageError.getClass().getSimpleName());
            cloudflareDeployStatus.setTextColor(colorError());
            return;
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("signal_cloudflare_custom_hostname", customHostname).apply();
        cloudflareAccountId.setText("");
        cloudflareApiToken.setText("");
        setCloudflareCredentialState(true, true, true);
        setCloudflareCredentialState(false, true, true);
        deployCloudflareButton.setEnabled(false);
        if (testWorkerButton != null) testWorkerButton.setEnabled(false);
        if (verifyCloudflareButton != null) verifyCloudflareButton.setEnabled(false);
        if (pairButton != null) pairButton.setEnabled(false);
        cloudflareDeployStatus.setText("Starting secure Cloudflare deployment…");
        cloudflareDeployStatus.setTextColor(colorTextSecondary());

        executor.execute(() -> {
            CloudflareProvisioner.Deployment deployment = null;
            try {
                deployment = CloudflareProvisioner.deploy(this, account, apiToken, chosenWorkerName,
                        customHostname, message -> runOnUiThread(() -> {
                            if (cloudflareDeployStatus != null) cloudflareDeployStatus.setText(message);
                        }));

                final CloudflareProvisioner.Deployment deployed = deployment;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString("signal_bridge_url", deployed.baseUrl)
                        .remove("signal_cloudflare_worker_name")
                        .apply();
                BridgeCredentialStore.saveControlCode(this, control);
                runOnUiThread(() -> {
                    baseUrl.setText(deployed.baseUrl);
                    setupCode.setText(deployed.setupCode);
                    setupNote.setText("New Worker SETUP_CODE saved encrypted on this phone. It remains available after pairing and can be restored here.");
                    setupNote.setTextColor(colorAccent());
                    accessUrl.setText("Private access URL is hidden. Use Copy private URL only when you need the link.");
                    status.setText("Cloudflare Worker deployed. Pairing this phone…");
                    cloudflareDeployStatus.setText("Worker and D1 are online. Pairing this Android device…");
                });

                final String healthUrl = deployed.baseUrl + "/api/health";
                runOnUiThread(() -> {
                    cloudflareDeployStatus.setText("FINAL HEALTH CHECK · GET " + healthUrl);
                    cloudflareDeployStatus.setTextColor(colorTextSecondary());
                });
                JSONObject health = SignalBridgeClient.checkHealth(deployed.baseUrl);
                CloudflareProvisioner.requireReadyHealth(health);
                final int healthHttpStatus = health.optInt("http_status", 200);

                byte[] tokenBytes = new byte[32];
                new SecureRandom().nextBytes(tokenBytes);
                StringBuilder device = new StringBuilder(64);
                for (byte value : tokenBytes) device.append(String.format(Locale.US, "%02x", value & 0xff));
                Arrays.fill(tokenBytes, (byte) 0);
                String deviceToken = device.toString();

                JSONObject paired = SignalBridgeClient.pair(deployed.baseUrl, deployed.setupCode,
                        control, deviceToken);
                if (!paired.optBoolean("paired")) {
                    throw new IllegalStateException("The Worker was deployed but did not confirm this phone's pairing.");
                }
                try {
                    SignalBridgeClient.updateDeviceProfile(deployed.baseUrl, deviceToken, DeviceProfile.collect(this));
                } catch (Exception ignored) { }
                BridgeCredentialStore.saveControlCode(this, control);
                BridgeCredentialStore.saveDeviceToken(this, deviceToken);

                runOnUiThread(() -> {
                    baseUrl.setText(deployed.baseUrl);
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .remove("signal_ai_session_expires_at").apply();
                    setupNote.setText("Worker SETUP_CODE is saved encrypted on this phone. Restore it here to re-pair after a device reset or credential replacement.");
                    accessUrl.setText("Private access URL is hidden. Use Copy private URL only when you need the link.");
                    status.setText("PAIRED · Cloudflare Worker · D1 database · device token encrypted on this phone.");
                    cloudflareDeployStatus.setText("HOSTED AND CONNECTED · Final check: GET " + healthUrl
                            + " returned HTTP " + healthHttpStatus + " (ready)"
                            + "\nDatabase: " + deployed.databaseName
                            + "\nWorker: " + deployed.workerName);
                    Toast.makeText(this, "AgentDroid is now hosted on your Cloudflare account and this phone is paired.", Toast.LENGTH_LONG).show();
                });
            } catch (Exception error) {
                String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
                if (message.length() > 300) message = message.substring(0, 297) + "…";
                final String detail = message;
                final CloudflareProvisioner.Deployment partial = deployment;
                runOnUiThread(() -> {
                    boolean phoneDnsUnavailable = SignalBridgeClient.isDnsResolutionFailure(error);
                    if (partial != null) {
                        baseUrl.setText(partial.baseUrl);
                        setupCode.setText(partial.setupCode);
                        setupNote.setText("Worker SETUP_CODE is saved encrypted on this phone. Use Restore saved secret if this field is cleared.");
                        setupNote.setTextColor(colorAccent());
                        accessUrl.setText("Private access URL is hidden. Use Copy private URL only when you need the link.");
                        if (phoneDnsUnavailable) {
                            status.setText("HOSTED · Worker and D1 deployed. This phone's DNS lookup is still pending.");
                            cloudflareDeployStatus.setText("HOSTED · Cloudflare attached " + partial.baseUrl
                                    + " and deployed the Worker and D1, but the final health request could not resolve the hostname. "
                                    + "Do not deploy again. The generated SETUP_CODE remains in the pairing field. Use Repair Cloudflare hostname to reassert the existing attachment, then test health and pairing.");
                            cloudflareDeployStatus.setTextColor(colorWarningTitle());
                        } else {
                            cloudflareDeployStatus.setText("HOSTED · The Worker was deployed, but the final GET "
                                    + partial.baseUrl + "/api/health or automatic pairing did not complete: " + detail
                                    + "\nThe generated SETUP_CODE is placed in the pairing field; retry the health check and pairing when the endpoint is reachable.");
                            cloudflareDeployStatus.setTextColor(colorError());
                        }
                    } else {
                        restoreSavedWorkerSetupSecret();
                        cloudflareDeployStatus.setText("Cloudflare deployment failed: " + detail
                                + "\nAgentDroid restored the last encrypted Worker setup secret saved on this phone, if available.");
                        cloudflareDeployStatus.setTextColor(colorError());
                    }
                });
            } finally {
                runOnUiThread(() -> {
                    deployCloudflareButton.setEnabled(true);
                    if (testWorkerButton != null) testWorkerButton.setEnabled(true);
                    if (verifyCloudflareButton != null) verifyCloudflareButton.setEnabled(true);
                    if (pairButton != null) pairButton.setEnabled(true);
                });
            }
        });
    }

    private String createControlCode() {
        SecureRandom random = new SecureRandom();
        StringBuilder code = new StringBuilder(12);
        code.append((char) ('1' + random.nextInt(9)));
        while (code.length() < 12) code.append((char) ('0' + random.nextInt(10)));
        return code.toString();
    }

    private void copyAccessUrl() {
        String base = SignalBridgeClient.normalizeBaseUrl(baseUrl.getText().toString());
        String code = "";
        String deviceToken = "";
        try {
            code = BridgeCredentialStore.readControlCode(this);
            deviceToken = BridgeCredentialStore.readDeviceToken(this);
        } catch (Exception e) {
            Toast.makeText(this, "Could not read the encrypted private connection credentials.", Toast.LENGTH_LONG).show();
            return;
        }
        if (base == null || !isControlCode(code) || deviceToken.isEmpty()) {
            Toast.makeText(this, "Pair AgentDroid before copying the private URL.", Toast.LENGTH_SHORT).show();
            return;
        }
        String privateUrl = base + "/secret=" + code + "/";
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            ClipData clip = ClipData.newPlainText("AgentDroid private URL", privateUrl);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(extras);
            }
            clipboard.setPrimaryClip(clip);
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                Toast.makeText(this, "Private URL copied. Treat it as a private access link.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private TextView label(String value) {
        TextView view = text(value);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setTextColor(colorLabel());
        view.setPadding(0, dp(10), 0, dp(5));
        return view;
    }

    private TextView text(String value) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(colorTextSecondary());
        view.setTextSize(13);
        view.setPadding(0, dp(5), 0, dp(5));
        return view;
    }

    private EditText field(String hint, int inputType) {
        EditText edit = new EditText(this);
        edit.setSingleLine(true);
        edit.setTextSize(15);
        edit.setTextColor(colorTextPrimary());
        edit.setHintTextColor(colorHint());
        edit.setHint(hint);
        edit.setInputType(inputType);
        edit.setPadding(dp(14), dp(7), dp(14), dp(7));
        edit.setBackground(roundRect(colorField(), 13, colorBorder()));
        edit.setMinHeight(dp(54));
        return edit;
    }

    private Button button(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(Color.WHITE);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(50));
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setBackground(roundRect(colorAccent(), 12, colorAccent()));
        return button;
    }

    private int themeColor(int light, int dark) {
        return darkTheme ? dark : light;
    }

    private int colorBackground() { return themeColor(0xfff4f7fb, 0xff0a101c); }
    private int colorSurface() { return themeColor(Color.WHITE, 0xff121c2c); }
    private int colorField() { return themeColor(0xfff8fafc, 0xff1b283b); }
    private int colorTextPrimary() { return themeColor(0xff172638, 0xffe8eff8); }
    private int colorTextSecondary() { return themeColor(0xff45536a, 0xffa5b4ca); }
    private int colorLabel() { return themeColor(0xff34445a, 0xffd7e2f0); }
    private int colorHint() { return themeColor(0xff8491a3, 0xff899ab2); }
    private int colorMuted() { return themeColor(0xff718198, 0xff9aabc3); }
    private int colorIcon() { return themeColor(0xff25364b, 0xffe1e9f5); }
    private int colorAccent() { return themeColor(0xff087f78, 0xff52d3c2); }
    private int colorAccentSurface() { return themeColor(0xffe7f4f2, 0xff183d40); }
    private int colorAccentBorder() { return themeColor(0xffc6e4df, 0xff2b5a55); }
    private int colorBorder() { return themeColor(0xffe5ebf2, 0xff2b3a51); }
    private int colorStatusSurface() { return themeColor(0xffedf6f4, 0xff173b39); }
    private int colorStatusBorder() { return themeColor(0xffd8eae6, 0xff2b5a53); }
    private int colorStatusText() { return themeColor(0xff245d57, 0xffa7e8df); }
    private int colorSuccess() { return themeColor(0xff18734a, 0xff75d6a6); }
    private int colorWarningSurface() { return themeColor(0xfffff6e8, 0xff3a2e1c); }
    private int colorWarningBorder() { return themeColor(0xffffe6c2, 0xff614927); }
    private int colorWarningTitle() { return themeColor(0xff8b5514, 0xfff4ca7b); }
    private int colorWarningText() { return themeColor(0xff80521d, 0xffe8d09d); }
    private int colorError() { return themeColor(0xffb54742, 0xffff8a80); }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        if (cloudflareApiToken != null) cloudflareApiToken.setText("");
        executor.shutdownNow();
        super.onDestroy();
    }
}

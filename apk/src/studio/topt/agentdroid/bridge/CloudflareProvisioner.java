package studio.topt.agentdroid.bridge;

import android.content.Context;
import android.content.res.AssetManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.IDN;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import studio.topt.agentdroid.security.BridgeCredentialStore;

public final class CloudflareProvisioner {
    private static final String API = "https://api.cloudflare.com/client/v4";
    private static final String[] MIGRATIONS = {
            "0001_initial.sql",
            "0002_connection_approval.sql",
            "0003_request_history_blocklist.sql",
            "0004_device_profile.sql",
            "0005_headless_browser_sessions.sql"
    };
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final MediaType MODULE = MediaType.get("application/javascript+module");
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .certificatePinner(CloudflareTlsPins.PINNER)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build();

    public interface ProgressListener {
        void onProgress(String message);
    }

    public static final class Deployment {
        public final String workerName;
        public final String databaseName;
        public final String databaseId;
        public final String baseUrl;
        public final String setupCode;

        private Deployment(String workerName, String databaseName, String databaseId,
                           String baseUrl, String setupCode) {
            this.workerName = workerName;
            this.databaseName = databaseName;
            this.databaseId = databaseId;
            this.baseUrl = baseUrl;
            this.setupCode = setupCode;
        }
    }

    private CloudflareProvisioner() { }

    public static String newWorkerName() {
        return "agentdroid-" + randomHex(6);
    }

    public static void verifyAccess(String accountId, String apiToken, String workerHostname,
                                    ProgressListener listener) throws Exception {
        String account = normalizeAccountId(accountId);
        String token = normalizeApiToken(apiToken);
        String hostname = normalizeCustomHostname(workerHostname);

        progress(listener, "Verifying your Cloudflare API token…");
        JSONObject verification = apiJson("GET", "/user/tokens/verify", token, null);
        JSONObject tokenInfo = verification.optJSONObject("result");
        String tokenStatus = tokenInfo == null ? "" : tokenInfo.optString("status", "");
        if (!"active".equalsIgnoreCase(tokenStatus)) {
            String status = tokenStatus.isEmpty() ? "unknown" : tokenStatus;
            throw new IllegalStateException("Cloudflare reports this API token as " + status
                    + ". Enable it or create a new active API token, then try again.");
        }

        progress(listener, "Checking the selected Cloudflare account…");
        JSONObject accountResponse = apiJson("GET", "/accounts/" + account, token, null);
        JSONObject accountInfo = accountResponse.optJSONObject("result");
        if (accountInfo == null || !account.equalsIgnoreCase(accountInfo.optString("id", ""))) {
            throw new IllegalStateException("Cloudflare did not confirm access to the account ID you entered. Check the ID and the token's account scope.");
        }

        progress(listener, "Checking D1 access…");
        apiJson("GET", "/accounts/" + account + "/d1/database?per_page=1&page=1", token, null);

        progress(listener, "Finding the active Cloudflare website zone for " + hostname + "…");
        JSONObject zone = resolveManagedZone(account, hostname, token);
        if (zone == null) {
            throw new IllegalStateException("The hostname " + hostname
                    + " is not covered by an active Cloudflare website zone in this account. Add and activate its root domain in Cloudflare Websites, then try again.");
        }
        progress(listener, "Cloudflare access verified for " + hostname
                + " in zone " + zone.optString("name", "") + ".");
    }

    public static String enableAiCrawling(String domain, String apiToken,
                                          ProgressListener listener) throws Exception {
        String zoneName = normalizeZoneName(domain);
        String token = normalizeApiToken(apiToken);

        progress(listener, "Finding " + zoneName + " in your Cloudflare zones…");
        JSONObject zonesResponse = apiJson("GET",
                "/zones?name=" + zoneName + "&per_page=20&page=1", token, null);
        JSONArray zones = zonesResponse.optJSONArray("result");
        JSONObject zone = null;
        if (zones != null) {
            for (int i = 0; i < zones.length(); i++) {
                JSONObject candidate = zones.optJSONObject(i);
                if (candidate != null && zoneName.equalsIgnoreCase(candidate.optString("name", ""))) {
                    if (zone != null) {
                        throw new IllegalStateException("Cloudflare returned more than one matching zone. Select the exact root domain and try again.");
                    }
                    zone = candidate;
                }
            }
        }
        if (zone == null) {
            throw new IllegalStateException("Cloudflare could not find the exact zone " + zoneName
                    + ". Enter the root domain that appears in your Cloudflare Websites list, and check that the API token has Zone Read permission.");
        }
        String zoneId = zone.optString("id", "").toLowerCase(java.util.Locale.ROOT);
        if (!zoneId.matches("[a-f0-9]{32}")) {
            throw new IllegalStateException("Cloudflare returned an invalid zone ID for " + zoneName + ".");
        }

        progress(listener, "Reading the current AI access settings for " + zoneName + "…");
        JSONObject currentResponse = apiJson("GET",
                "/zones/" + zoneId + "/bot_management", token, null);
        JSONObject current = currentResponse.optJSONObject("result");
        if (current == null) {
            throw new IllegalStateException("Cloudflare did not return the current Bot Management settings for " + zoneName + ".");
        }

        JSONObject update = copyWritableBotManagementSettings(current);
        JSONObject agents = current.optJSONObject("ai_agents");
        agents = agents == null ? new JSONObject() : new JSONObject(agents.toString());
        String[] personalAgents = {
                "openai_agent", "anthropic_agent", "google_agent", "instinct", "muse"
        };
        for (String agent : personalAgents) agents.put(agent, "disabled");

        update.put("ai_user", "disabled");
        update.put("ai_search", "disabled");
        update.put("ai_agents", agents);
        update.put("bot_preference_sync_enabled", true);
        update.put("crawler_protection", "disabled");
        if (update.has("ai_bots_protection")) {
            update.put("ai_bots_protection", "disabled");
        }

        progress(listener, "Allowing AI agents and search crawlers while preserving your AI training policy…");
        apiJson("PUT", "/zones/" + zoneId + "/bot_management", token, update);

        progress(listener, "Verifying the updated Cloudflare AI access settings…");
        JSONObject verifiedResponse = apiJson("GET",
                "/zones/" + zoneId + "/bot_management", token, null);
        JSONObject verified = verifiedResponse.optJSONObject("result");
        if (verified == null
                || !"disabled".equalsIgnoreCase(verified.optString("ai_user", ""))
                || !"disabled".equalsIgnoreCase(verified.optString("ai_search",
                        verified.optString("aisearch", "")))
                || !"disabled".equalsIgnoreCase(verified.optString("crawler_protection", ""))
                || !verified.optBoolean("bot_preference_sync_enabled", false)) {
            throw new IllegalStateException("Cloudflare accepted the update but did not confirm that AI agents, search crawlers and crawler protection are set to Allow. Review the zone's Bot Management settings.");
        }
        JSONObject verifiedAgents = verified.optJSONObject("ai_agents");
        if (verifiedAgents == null) {
            throw new IllegalStateException("Cloudflare did not return the personal AI agent policies for verification.");
        }
        for (String agent : personalAgents) {
            if (!"disabled".equalsIgnoreCase(verifiedAgents.optString(agent, ""))) {
                throw new IllegalStateException("Cloudflare did not confirm the Allow setting for " + agent + ".");
            }
        }
        if (verified.has("ai_bots_protection")
                && !"disabled".equalsIgnoreCase(verified.optString("ai_bots_protection", ""))) {
            throw new IllegalStateException("Cloudflare's legacy AI crawler protection remains enabled. Review the zone's AI crawler settings.");
        }

        return "AI agents and AI search crawlers are allowed for " + zoneName
                + ". Cloudflare-managed robots.txt preference sync is enabled, and the existing AI model-training preference and unrelated security settings were preserved.";
    }

    private static JSONObject copyWritableBotManagementSettings(JSONObject current) throws Exception {
        String[] writableKeys = {
                "ai_agents", "ai_bots_migration_opt_out", "ai_bots_protection",
                "ai_search", "ai_training", "ai_user",
                "auto_update_model", "bot_preference_sync_enabled", "bm_cookie_enabled", "cf_robots_variant",
                "content_bots_protection", "crawler_protection", "enable_js", "fight_mode",
                "is_robots_txt_managed", "jsd_api_results_enabled", "optimize_wordpress",
                "sbfm_definitely_automated", "sbfm_likely_automated",
                "sbfm_static_resource_protection", "sbfm_verified_bots", "suppress_session_score"
        };
        JSONObject result = new JSONObject();
        for (String key : writableKeys) {
            if (current.has(key) && !current.isNull(key)) {
                result.put(key, current.get(key));
            }
        }
        return result;
    }

    private static String normalizeZoneName(String value) throws Exception {
        String input = value == null ? "" : value.trim();
        if (input.isEmpty() || input.length() > 2048) {
            throw new IllegalArgumentException("Enter the root domain from your Cloudflare Websites list, for example example.com.");
        }
        if (input.regionMatches(true, 0, "https://", 0, 8)
                || input.regionMatches(true, 0, "http://", 0, 7)) {
            URL url = new URL(input);
            if (url.getUserInfo() != null || url.getHost() == null || url.getHost().isEmpty()) {
                throw new IllegalArgumentException("Enter a valid public website domain without a username or password.");
            }
            input = url.getHost();
        } else {
            if (input.contains("://")) {
                throw new IllegalArgumentException("Use a domain name or an HTTP/HTTPS website URL.");
            }
            int pathStart = input.indexOf('/');
            if (pathStart >= 0) input = input.substring(0, pathStart);
            if (input.indexOf(':') >= 0 || input.indexOf('@') >= 0
                    || input.indexOf('?') >= 0 || input.indexOf('#') >= 0) {
                throw new IllegalArgumentException("Enter only the root domain, without a port or credentials.");
            }
        }
        input = input.toLowerCase(java.util.Locale.ROOT);
        if (input.startsWith("www.")) input = input.substring(4);
        if (input.endsWith(".")) input = input.substring(0, input.length() - 1);
        String domain;
        try {
            domain = IDN.toASCII(input, IDN.USE_STD3_ASCII_RULES)
                    .toLowerCase(java.util.Locale.ROOT);
        } catch (IllegalArgumentException invalidDomain) {
            throw new IllegalArgumentException("The website domain is not valid.");
        }
        if ("workers.dev".equals(domain) || domain.endsWith(".workers.dev")) {
            throw new IllegalArgumentException("This is a Cloudflare workers.dev address, not a website zone in your Cloudflare Websites list. Cloudflare manages the shared workers.dev zone, so its AI crawler policy cannot be changed with the Zone Bot Management API. To use this button, enter a root domain you own that is listed under Cloudflare Websites, such as example.com. To make the AgentDroid Worker itself easier for automated clients to reach, use a descriptive User-Agent or attach a custom domain and create a narrowly scoped security rule; the workers.dev Browser Integrity Check cannot be disabled per Worker.");
        }
        if (domain.length() > 253 || domain.indexOf('.') < 1
                || domain.matches("[0-9.]+")) {
            throw new IllegalArgumentException("Enter a Cloudflare root domain such as example.com, not an IP address.");
        }
        String[] labels = domain.split("\\.", -1);
        if (labels.length < 2 || labels[labels.length - 1].length() < 2) {
            throw new IllegalArgumentException("Enter a valid Cloudflare root domain such as example.com.");
        }
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63
                    || !label.matches("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?")) {
                throw new IllegalArgumentException("The website domain contains an invalid name segment.");
            }
        }
        return domain;
    }

    public static String normalizeCustomHostname(String value) throws Exception {
        String input = value == null ? "" : value.trim();
        if (input.isEmpty() || input.length() > 2048) {
            throw new IllegalArgumentException("Enter a custom hostname in a Cloudflare website zone you own, such as signal.example.com.");
        }
        if (input.regionMatches(true, 0, "https://", 0, 8)) {
            URL url = new URL(input);
            if (url.getUserInfo() != null || url.getHost() == null || url.getHost().isEmpty()
                    || (url.getPort() != -1 && url.getPort() != 443)
                    || (url.getPath() != null && !url.getPath().isEmpty() && !"/".equals(url.getPath()))
                    || url.getQuery() != null || url.getRef() != null) {
                throw new IllegalArgumentException("Enter only a custom hostname or its HTTPS origin, without paths, ports or credentials.");
            }
            input = url.getHost();
        } else if (input.contains("://") || input.indexOf('/') >= 0
                || input.indexOf(':') >= 0 || input.indexOf('@') >= 0
                || input.indexOf('?') >= 0 || input.indexOf('#') >= 0) {
            throw new IllegalArgumentException("Enter only a custom hostname, such as signal.example.com.");
        }
        if (input.endsWith(".")) input = input.substring(0, input.length() - 1);
        String hostname;
        try {
            hostname = IDN.toASCII(input, IDN.USE_STD3_ASCII_RULES)
                    .toLowerCase(java.util.Locale.ROOT);
        } catch (IllegalArgumentException invalidDomain) {
            throw new IllegalArgumentException("The custom hostname is not valid.");
        }
        if (hostname.length() > 253 || hostname.indexOf('.') < 1
                || hostname.matches("[0-9.]+")
                || "workers.dev".equals(hostname) || hostname.endsWith(".workers.dev")) {
            throw new IllegalArgumentException("Use a hostname in a Cloudflare website zone you own, not an IP address or a workers.dev address.");
        }
        String[] labels = hostname.split("\\.", -1);
        if (labels.length < 2 || labels[labels.length - 1].length() < 2) {
            throw new IllegalArgumentException("Enter a valid custom hostname such as signal.example.com.");
        }
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63
                    || !label.matches("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?")) {
                throw new IllegalArgumentException("The custom hostname contains an invalid name segment.");
            }
        }
        return hostname;
    }

    public static Deployment deploy(Context context, String accountId, String apiToken,
                                    String workerName, String workerHostname,
                                    ProgressListener listener) throws Exception {
        String account = normalizeAccountId(accountId);
        String token = normalizeApiToken(apiToken);
        String hostname = normalizeCustomHostname(workerHostname);
        verifyAccess(account, token, hostname, listener);
        try {
            BridgeCredentialStore.saveCloudflareCredentials(context, account, token);
        } catch (Exception storageError) {
            throw new IllegalStateException("Cloudflare access was verified, but the Account ID and API token could not be saved securely on this phone. No Cloudflare resources were created.", storageError);
        }
        String name = normalizeWorkerName(workerName);
        String databaseName = name + "-db";
        String setupCode = randomHex(32);

        progress(listener, "Checking for the AgentDroid D1 database…");
        JSONObject databases = apiJson("GET",
                "/accounts/" + account + "/d1/database?per_page=100&page=1", token, null);
        String databaseId = findDatabase(databases.optJSONArray("result"), databaseName);
        if (databaseId == null) {
            progress(listener, "Creating your private D1 database…");
            JSONObject create = new JSONObject();
            create.put("name", databaseName);
            JSONObject created = apiJson("POST", "/accounts/" + account + "/d1/database", token, create);
            databaseId = created.optJSONObject("result") == null ? "" :
                    created.optJSONObject("result").optString("uuid", "");
            if (databaseId.isEmpty()) throw new IllegalStateException("Cloudflare created the database but did not return its ID.");
        } else {
            progress(listener, "Reusing the existing AgentDroid D1 database…");
        }

        progress(listener, "Applying the AgentDroid database migrations…");
        applyMigrations(context, account, databaseId, token);

        progress(listener, "Checking the current Worker attached to " + hostname + " without detaching it…");
        validateExistingHostnameBinding(account, name, hostname, token, listener);

        String previousSetupCode = BridgeCredentialStore.readWorkerSetupSecret(context);
        BridgeCredentialStore.saveWorkerSetupSecret(context, setupCode);
        progress(listener, "Updating the AgentDroid Worker script in place while keeping its Custom Domain attached…");
        try {
            uploadWorker(context, account, name, databaseId, setupCode, token);
        } catch (Exception uploadError) {
            try {
                if (previousSetupCode.isEmpty()) {
                    BridgeCredentialStore.clearWorkerSetupSecret(context);
                } else {
                    BridgeCredentialStore.saveWorkerSetupSecret(context, previousSetupCode);
                }
            } catch (Exception restoreError) {
                uploadError.addSuppressed(restoreError);
            }
            throw uploadError;
        }

        progress(listener, "Confirming the existing Cloudflare hostname attachment…");
        attachWorkerDomain(account, name, hostname, token);
        BridgeCredentialStore.saveCloudflareWorkerName(context, name);

        String baseUrl = "https://" + hostname;
        progress(listener, "Custom domain attached. The final readiness step will request "
                + baseUrl + "/api/health directly before pairing this phone; no five-minute DNS polling countdown is used.");
        return new Deployment(name, databaseName, databaseId, baseUrl, setupCode);
    }

    private static void validateExistingHostnameBinding(String account, String workerName,
                                                         String hostname, String token,
                                                         ProgressListener listener) throws Exception {
        JSONObject zone = resolveManagedZone(account, hostname, token);
        if (zone == null) {
            throw new IllegalStateException("The custom hostname is not covered by an active Cloudflare zone in this account.");
        }

        JSONObject existing = findExactWorkerDomain(account, hostname, token);
        if (existing == null) {
            progress(listener, "No existing Custom Domain binding was found. Cloudflare will create the hostname attachment and managed DNS record.");
            return;
        }

        if (!zone.optString("id", "").equalsIgnoreCase(existing.optString("zone_id", ""))) {
            throw new IllegalStateException("The existing hostname attachment belongs to a different Cloudflare zone. AgentDroid stopped without changing it.");
        }

        String currentWorker = existing.optString("service", "").trim();
        if (currentWorker.isEmpty()) {
            throw new IllegalStateException("Cloudflare did not identify the Worker currently attached to "
                    + hostname + ". AgentDroid stopped without changing the domain.");
        }

        if (workerName.equalsIgnoreCase(currentWorker)) {
            progress(listener, "The hostname is already attached to this AgentDroid Worker. Its DNS record and certificate will stay attached while the script is updated.");
        } else {
            progress(listener, "The hostname is currently attached to Worker '" + currentWorker
                    + "'. Cloudflare will reassign only this hostname with override_existing_origin; the old Worker script and its data will be kept.");
        }
    }

    private static JSONObject findExactWorkerDomain(String account, String hostname,
                                                    String token) throws Exception {
        String domainsPath = "/accounts/" + account + "/workers/domains?hostname="
                + hostname + "&per_page=100&page=1";
        JSONObject response = apiJson("GET", domainsPath, token, null);
        JSONArray domains = response.optJSONArray("result");
        JSONObject match = null;
        if (domains != null) {
            for (int i = 0; i < domains.length(); i++) {
                JSONObject candidate = domains.optJSONObject(i);
                if (candidate == null || !hostname.equalsIgnoreCase(candidate.optString("hostname", ""))) continue;
                if (match != null) {
                    throw new IllegalStateException("Cloudflare returned duplicate custom-domain attachments for "
                            + hostname + ". Resolve the duplicate entries in Cloudflare before continuing.");
                }
                match = candidate;
            }
        }
        return match;
    }

    private static void attachWorkerDomain(String account, String workerName,
                                           String hostname, String token) throws Exception {
        JSONObject zone = resolveManagedZone(account, hostname, token);
        if (zone == null) {
            throw new IllegalStateException("The custom hostname is not covered by an active Cloudflare zone in this account.");
        }

        JSONObject existing = findExactWorkerDomain(account, hostname, token);
        boolean replacingAnotherWorker = false;
        if (existing != null) {
            String owner = existing.optString("service", "").trim();
            if (owner.isEmpty()) {
                throw new IllegalStateException("Cloudflare did not identify the Worker currently attached to "
                        + hostname + ". AgentDroid stopped without changing the domain.");
            }
            if (!zone.optString("id", "").equalsIgnoreCase(existing.optString("zone_id", ""))) {
                throw new IllegalStateException("The existing hostname attachment belongs to a different Cloudflare zone. AgentDroid stopped without changing it.");
            }
            replacingAnotherWorker = !workerName.equalsIgnoreCase(owner);
        }

        JSONObject domain = new JSONObject();
        domain.put("hostname", hostname);
        domain.put("service", workerName);
        domain.put("zone_id", zone.optString("id", ""));
        domain.put("zone_name", zone.optString("name", ""));
        domain.put("enabled", true);
        domain.put("previews_enabled", false);
        if (replacingAnotherWorker) {
            domain.put("override_existing_origin", true);
        }

        JSONObject response = apiJson("PUT", "/accounts/" + account + "/workers/domains", token, domain);
        JSONObject result = response.optJSONObject("result");
        if (result == null || !hostname.equalsIgnoreCase(result.optString("hostname", ""))
                || !workerName.equalsIgnoreCase(result.optString("service", ""))
                || !result.optBoolean("enabled", true)) {
            throw new IllegalStateException("Cloudflare did not confirm that " + hostname
                    + " is enabled and attached to the AgentDroid Worker.");
        }

        JSONObject verified = findExactWorkerDomain(account, hostname, token);
        if (verified == null || !workerName.equalsIgnoreCase(verified.optString("service", ""))
                || !verified.optBoolean("enabled", false)
                || !zone.optString("id", "").equalsIgnoreCase(verified.optString("zone_id", ""))) {
            throw new IllegalStateException("Cloudflare accepted the Custom Domain request but the follow-up API check did not confirm the enabled AgentDroid hostname binding.");
        }
    }

    public static String repairCustomDomain(String accountId, String apiToken,
                                            String workerName, String workerHostname,
                                            ProgressListener listener) throws Exception {
        String account = normalizeAccountId(accountId);
        String token = normalizeApiToken(apiToken);
        String name = normalizeWorkerName(workerName);
        String hostname = normalizeCustomHostname(workerHostname);

        verifyAccess(account, token, hostname, listener);
        validateExistingHostnameBinding(account, name, hostname, token, listener);
        progress(listener, "Reasserting the current hostname attachment through Cloudflare without uploading the Worker or changing D1…");
        attachWorkerDomain(account, name, hostname, token);
        return "Cloudflare confirms that " + hostname + " is enabled and attached to AgentDroid Worker '"
                + name + "'. No Worker script, D1 database, database rows or workers.dev route was deleted or changed.";
    }

    public static void requireReadyHealth(JSONObject health) {
        if (health == null) {
            throw new IllegalStateException("The final GET /api/health returned no JSON response.");
        }
        if (!"agentdroid-signal".equals(health.optString("service", ""))
                || !"ready".equals(health.optString("status", ""))
                || !"ready".equals(health.optString("database", ""))
                || !"ready".equals(health.optString("schema", ""))
                || !"configured".equals(health.optString("pairing_secret", ""))) {
            throw new IllegalStateException("The final GET /api/health did not confirm that the AgentDroid Worker, D1 database, schema and pairing secret are ready.");
        }
        JSONArray missingTables = health.optJSONArray("missing_tables");
        if (missingTables == null || missingTables.length() != 0) {
            throw new IllegalStateException("The final GET /api/health reported missing or unverified database tables. Missing tables: "
                    + (missingTables == null ? "not reported" : missingTables.toString()));
        }
        int httpStatus = health.optInt("http_status", 0);
        if (httpStatus < 200 || httpStatus >= 300) {
            throw new IllegalStateException("The final GET /api/health returned HTTP " + httpStatus + " instead of a successful response.");
        }
    }

    private static void applyMigrations(Context context, String account, String databaseId,
                                        String token) throws Exception {
        d1Query(account, databaseId, token,
                "CREATE TABLE IF NOT EXISTS d1_migrations (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "name TEXT UNIQUE, " +
                        "applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL);", null);

        Set<String> applied = new HashSet<String>();
        JSONObject history = d1Query(account, databaseId, token,
                "SELECT name FROM d1_migrations ORDER BY id;", null);
        JSONArray resultSets = history.optJSONArray("result");
        if (resultSets != null && resultSets.length() > 0) {
            JSONObject first = resultSets.optJSONObject(0);
            JSONArray rows = first == null ? null : first.optJSONArray("results");
            if (rows != null) {
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (row != null) applied.add(row.optString("name", ""));
                }
            }
        }

        for (String migration : MIGRATIONS) {
            if (applied.contains(migration)) continue;
            String sql = readAsset(context.getAssets(), "cloudflare/migrations/" + migration);
            if (sql.trim().isEmpty()) throw new IllegalStateException("Bundled migration is empty: " + migration);
            d1Query(account, databaseId, token, sql, null);
            JSONObject record = new JSONObject();
            record.put("sql", "INSERT INTO d1_migrations (name) VALUES (?);");
            record.put("params", new JSONArray().put(migration));
            JSONObject stored = apiJson("POST",
                    "/accounts/" + account + "/d1/database/" + databaseId + "/query",
                    token, record);
            ensureD1QuerySuccess(stored, migration + " migration tracking");
        }

        JSONObject tablesResponse = d1Query(account, databaseId, token,
                "SELECT name FROM sqlite_master WHERE type = 'table';", null);
        Set<String> tables = new HashSet<String>();
        JSONArray tableSets = tablesResponse.optJSONArray("result");
        if (tableSets != null && tableSets.length() > 0) {
            JSONObject first = tableSets.optJSONObject(0);
            JSONArray rows = first == null ? null : first.optJSONArray("results");
            if (rows != null) {
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (row != null) tables.add(row.optString("name", ""));
                }
            }
        }
        String[] required = {"bridge_config", "jobs", "auth_limits", "approval_requests",
                "blocked_requesters", "headless_browser_sessions"};
        for (String table : required) {
            if (!tables.contains(table)) throw new IllegalStateException("D1 migration did not create the required table: " + table);
        }
    }

    private static JSONObject d1Query(String account, String databaseId, String token,
                                      String sql, JSONArray params) throws Exception {
        JSONObject body = new JSONObject();
        body.put("sql", sql);
        if (params != null) body.put("params", params);
        JSONObject response = apiJson("POST",
                "/accounts/" + account + "/d1/database/" + databaseId + "/query", token, body);
        ensureD1QuerySuccess(response, "D1 SQL");
        return response;
    }

    private static void ensureD1QuerySuccess(JSONObject response, String operation) throws Exception {
        JSONArray results = response.optJSONArray("result");
        if (results == null) return;
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.optJSONObject(i);
            if (item != null && !item.optBoolean("success", true)) {
                throw new IllegalStateException(operation + " failed: " + item.optString("error", "Unknown D1 error."));
            }
        }
    }

    private static JSONObject resolveManagedZone(String account, String hostname,
                                                 String token) throws Exception {
        String[] labels = hostname.split("\\.", -1);
        for (int start = 0; start < labels.length - 1; start++) {
            StringBuilder zoneName = new StringBuilder();
            for (int i = start; i < labels.length; i++) {
                if (zoneName.length() > 0) zoneName.append('.');
                zoneName.append(labels[i]);
            }
            String candidate = zoneName.toString();
            JSONObject response = apiJson("GET",
                    "/zones?name=" + candidate + "&account.id=" + account + "&status=active&per_page=50&page=1",
                    token, null);
            JSONArray zones = response.optJSONArray("result");
            if (zones == null) continue;
            for (int i = 0; i < zones.length(); i++) {
                JSONObject zone = zones.optJSONObject(i);
                if (zone == null || !candidate.equalsIgnoreCase(zone.optString("name", ""))) continue;
                if (!"active".equalsIgnoreCase(zone.optString("status", ""))) continue;
                if (zone.optString("id", "").isEmpty()) {
                    throw new IllegalStateException("Cloudflare found the zone but did not return its zone ID.");
                }
                return zone;
            }
        }
        return null;
    }

    private static void uploadWorker(Context context, String account, String workerName,
                                     String databaseId, String setupCode, String token) throws Exception {
        byte[] worker = readAssetBytes(context.getAssets(), "cloudflare/worker.mjs");
        try {
            JSONObject metadata = new JSONObject();
            metadata.put("main_module", "worker.mjs");
            metadata.put("compatibility_date", "2026-12-28");
            metadata.put("compatibility_flags", new JSONArray().put("nodejs_compat"));
            JSONArray bindings = new JSONArray();
            bindings.put(new JSONObject().put("type", "d1").put("name", "DB").put("id", databaseId));
            bindings.put(new JSONObject().put("type", "browser").put("name", "BROWSER"));
            bindings.put(new JSONObject().put("type", "secret_text").put("name", "SETUP_CODE").put("text", setupCode));
            metadata.put("bindings", bindings);

            MultipartBody body = new MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("metadata", "metadata.json",
                            RequestBody.create(metadata.toString().getBytes(StandardCharsets.UTF_8), JSON))
                    .addFormDataPart("worker.mjs", "worker.mjs", RequestBody.create(worker, MODULE))
                    .build();

            Request request = new Request.Builder()
                    .url(API + "/accounts/" + account + "/workers/scripts/" + workerName)
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/json")
                    .put(body)
                    .build();
            try (Response response = HTTP.newCall(request).execute()) {
                JSONObject payload = readResponse(response);
                if (!response.isSuccessful() || (payload.has("success") && !payload.optBoolean("success"))) {
                    throw cloudflareError(response.code(), payload, "PUT",
                            "/accounts/" + account + "/workers/scripts/" + workerName);
                }
            }
        } finally {
            java.util.Arrays.fill(worker, (byte) 0);
        }
    }

    private static JSONObject apiJson(String method, String path, String token,
                                      JSONObject body) throws Exception {
        Request.Builder builder = new Request.Builder()
                .url(API + path)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json");
        if (body == null) {
            if ("GET".equalsIgnoreCase(method)) builder.get();
            else if ("DELETE".equalsIgnoreCase(method)) builder.delete();
            else builder.method(method, null);
        } else {
            RequestBody requestBody = RequestBody.create(body.toString().getBytes(StandardCharsets.UTF_8), JSON);
            builder.method(method, requestBody);
        }
        try (Response response = HTTP.newCall(builder.build()).execute()) {
            JSONObject payload = readResponse(response);
            if (!response.isSuccessful() || (payload.has("success") && !payload.optBoolean("success"))) {
                throw cloudflareError(response.code(), payload, method, path);
            }
            return payload;
        }
    }

    private static JSONObject readResponse(Response response) throws Exception {
        if (response.body() == null) return new JSONObject();
        String raw = response.body().string();
        if (raw.trim().isEmpty()) return new JSONObject();
        if (raw.length() > 600000) throw new IllegalStateException("Cloudflare returned an unexpectedly large response.");
        try {
            return new JSONObject(raw);
        } catch (Exception error) {
            throw new IllegalStateException("Cloudflare returned an unreadable API response (HTTP " + response.code() + ").");
        }
    }

    private static CloudflareApiException cloudflareError(int status, JSONObject payload, String method, String path) {
        JSONArray errors = payload.optJSONArray("errors");
        int errorCode = -1;
        String cloudflareMessage = "";
        if (errors != null && errors.length() > 0) {
            JSONObject first = errors.optJSONObject(0);
            if (first != null) {
                errorCode = first.optInt("code", -1);
                cloudflareMessage = first.optString("message", "");
            }
        }

        String message;
        if (status == 401) {
            message = "Cloudflare rejected the API token (HTTP 401). Use an active API Token, not a Global API Key. Paste the full token and check that it has not expired or been restricted to a different client IP.";
        } else if (status == 403) {
            String operation = safeApiOperation(method, path);
            if (path.contains("/bot_management")) {
                message = "Cloudflare denied " + operation + " (HTTP 403). This AI Website Access action requires Zone: Bot Management Read for GET or Bot Management Edit/Write for PUT, scoped to the root website zone. It does not use the AgentDroid Worker hostname.";
            } else if (path.contains("/workers/domains")) {
                message = "Cloudflare denied " + operation + " (HTTP 403). The token needs Account: Workers Scripts Edit (called Workers Scripts Write in the API reference) for this account. Also confirm the token includes the account that owns the root zone.";
            } else if (path.contains("/workers/scripts/")) {
                message = "Cloudflare denied " + operation + " (HTTP 403). The token needs Account: Workers Scripts Edit (called Workers Scripts Write in the API reference) for this account.";
            } else if (path.contains("/d1/database")) {
                message = "Cloudflare denied " + operation + " (HTTP 403). The token needs Account: D1 Edit (called D1 Write in the API reference) for this account. D1 Read also permits listing databases, but creation and SQL migrations require D1 Edit/Write.";
            } else if (path.startsWith("/zones")) {
                message = "Cloudflare denied " + operation + " (HTTP 403). The token needs Zone: Zone Read, scoped to the active root zone (toptstudio.xyz), and the token must include the Cloudflare account that owns that zone.";
            } else if (path.startsWith("/accounts/")) {
                message = "Cloudflare denied " + operation + " (HTTP 403). Check Account: Workers Scripts Edit (API name: Workers Scripts Write), the selected Account ID, and that the token is scoped to this account.";
            } else {
                message = "Cloudflare denied " + operation + " (HTTP 403). Check the token's permission for this API operation and confirm its account/zone resource scope.";
            }
        } else if (status == 409 && path.contains("/workers/domains")) {
            message = "Cloudflare could not reassign this Custom Domain (HTTP 409). Check the exact hostname in Cloudflare DNS: a pre-existing CNAME on that same hostname prevents a Worker Custom Domain. Do not delete unrelated DNS records. Resolve only the exact-hostname conflict, then use Repair Cloudflare hostname again.";
        } else if (status == 404) {
            message = "Cloudflare could not find the requested account or resource (HTTP 404). Check the Account ID and confirm the resource exists.";
        } else {
            message = "Cloudflare API request failed (HTTP " + status + ").";
        }
        if (errorCode >= 0) message += " Error code: " + errorCode + ".";
        if (!cloudflareMessage.isEmpty() && !cloudflareMessage.equalsIgnoreCase("request was rejected.")) {
            String detail = cloudflareMessage.length() > 180
                    ? cloudflareMessage.substring(0, 177) + "…" : cloudflareMessage;
            message += " Cloudflare detail: " + detail;
        }
        return new CloudflareApiException(status, errorCode, message);
    }

    private static String safeApiOperation(String method, String path) {
        String safePath = path == null ? "/" : path;
        safePath = safePath.replaceAll("/accounts/[a-fA-F0-9]{32}", "/accounts/{account_id}");
        safePath = safePath.replaceAll("/zones/[a-fA-F0-9]{32}", "/zones/{zone_id}");
        return (method == null ? "API request" : method.toUpperCase(java.util.Locale.ROOT))
                + " " + safePath;
    }

    private static final class CloudflareApiException extends Exception {
        final int status;
        final int errorCode;

        CloudflareApiException(int status, int errorCode, String message) {
            super(message);
            this.status = status;
            this.errorCode = errorCode;
        }
    }

    private static String findDatabase(JSONArray databases, String expectedName) {
        if (databases == null) return null;
        for (int i = 0; i < databases.length(); i++) {
            JSONObject row = databases.optJSONObject(i);
            if (row != null && expectedName.equals(row.optString("name"))) {
                String id = row.optString("uuid", "");
                if (!id.isEmpty()) return id;
            }
        }
        return null;
    }

    private static String normalizeApiToken(String value) {
        String token = value == null ? "" : value.trim();
        if (token.length() < 20 || token.length() > 512) {
            throw new IllegalArgumentException("Enter a valid Cloudflare API token.");
        }
        for (int i = 0; i < token.length(); i++) {
            if (Character.isWhitespace(token.charAt(i))) {
                throw new IllegalArgumentException("The Cloudflare API token contains spaces or line breaks. Paste the complete token as one continuous value.");
            }
        }
        return token;
    }

    private static String normalizeAccountId(String value) {
        String account = value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
        if (!account.matches("[a-f0-9]{32}")) {
            throw new IllegalArgumentException("Cloudflare Account ID must contain exactly 32 hexadecimal characters.");
        }
        return account;
    }

    private static String normalizeWorkerName(String value) {
        String name = value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
        if (!name.matches("[a-z0-9][a-z0-9-]{1,56}[a-z0-9]")) {
            throw new IllegalArgumentException("Invalid AgentDroid Worker name.");
        }
        return name;
    }

    private static String randomHex(int bytes) {
        byte[] data = new byte[bytes];
        new SecureRandom().nextBytes(data);
        StringBuilder output = new StringBuilder(bytes * 2);
        for (byte value : data) output.append(String.format(java.util.Locale.US, "%02x", value & 0xff));
        java.util.Arrays.fill(data, (byte) 0);
        return output.toString();
    }

    private static String readAsset(AssetManager assets, String path) throws Exception {
        return new String(readAssetBytes(assets, path), StandardCharsets.UTF_8);
    }

    private static byte[] readAssetBytes(AssetManager assets, String path) throws Exception {
        try (InputStream input = assets.open(path); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > 12_000_000) throw new IllegalStateException("Bundled Cloudflare Worker asset exceeds the size limit.");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private static void progress(ProgressListener listener, String message) {
        if (listener != null) listener.onProgress(message);
    }
}

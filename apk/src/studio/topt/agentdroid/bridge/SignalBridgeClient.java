package studio.topt.agentdroid.bridge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class SignalBridgeClient {
    private static final int MAX_RESPONSE_BYTES = 300000;
    private static final MediaType JSON_TYPE = MediaType.get("application/json; charset=utf-8");
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .protocols(Arrays.asList(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .certificatePinner(CloudflareTlsPins.PINNER)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build();

    private static volatile String lastProtocol = "Not connected";

    private SignalBridgeClient() { }

    public static String getLastProtocolLabel() {
        String protocol = lastProtocol;
        if ("h2".equalsIgnoreCase(protocol)) return "HTTP/2";
        if ("http/1.1".equalsIgnoreCase(protocol)) return "HTTP/1.1";
        return protocol;
    }

    public static JSONObject checkHealth(String baseUrl) throws Exception {
        Request request = requestBuilder(endpoint(baseUrl, "/api/health"), null, null)
                .get()
                .build();
        try (Response response = HTTP.newCall(request).execute()) {
            rememberProtocol(response);
            String content = readBody(response);
            JSONObject result = content.isEmpty() ? new JSONObject() : new JSONObject(content);
            if (result.has("database") && result.has("pairing_secret")) {
                result.put("http_status", response.code());
                return result;
            }
            if (!response.isSuccessful()) throw serverError(response.code(), content);
            return result;
        }
    }

    public static JSONObject pair(String baseUrl, String setupCode, String controlCode, String deviceToken) throws Exception {
        JSONObject body = new JSONObject();
        body.put("control_code", controlCode);
        body.put("device_token", deviceToken);
        return request("POST", endpoint(baseUrl, "/api/pair"), null, setupCode, body);
    }

    public static JSONObject poll(String baseUrl, String deviceToken) throws Exception {
        Request request = requestBuilder(endpoint(baseUrl, "/api/device/next"), deviceToken, null)
                .get()
                .build();
        try (Response response = HTTP.newCall(request).execute()) {
            rememberProtocol(response);
            if (response.code() == 204) return null;
            String content = readBody(response);
            if (!response.isSuccessful()) throw serverError(response.code(), content);
            return new JSONObject(content);
        }
    }

    public static JSONArray pendingApprovals(String baseUrl, String deviceToken) throws Exception {
        JSONObject response = get(endpoint(baseUrl, "/api/device/approvals"), deviceToken);
        JSONArray requests = response.optJSONArray("requests");
        return requests == null ? new JSONArray() : requests;
    }

    public static JSONObject decideApproval(String baseUrl, String deviceToken, String approvalId,
                                            String decision, String verificationCode) throws Exception {
        JSONObject body = new JSONObject();
        body.put("approval_id", approvalId);
        body.put("decision", decision);
        body.put("verification_code", verificationCode == null ? "" : verificationCode);
        return request("POST", endpoint(baseUrl, "/api/device/approval"), deviceToken, null, body);
    }

    public static JSONObject updateDeviceProfile(String baseUrl, String deviceToken, JSONObject profile) throws Exception {
        JSONObject body = new JSONObject();
        body.put("profile", profile == null ? new JSONObject() : profile);
        return request("POST", endpoint(baseUrl, "/api/device/profile"), deviceToken, null, body);
    }

    public static JSONObject getHistory(String baseUrl, String deviceToken) throws Exception {
        return get(endpoint(baseUrl, "/api/device/history"), deviceToken);
    }

    public static JSONObject getBlocklist(String baseUrl, String deviceToken) throws Exception {
        return get(endpoint(baseUrl, "/api/device/blocklist"), deviceToken);
    }

    public static JSONObject setBlocked(String baseUrl, String deviceToken, String ip, boolean blocked) throws Exception {
        JSONObject body = new JSONObject();
        body.put("ip", ip);
        body.put("action", blocked ? "block" : "unblock");
        return request("POST", endpoint(baseUrl, "/api/device/block"), deviceToken, null, body);
    }

    public static JSONObject complete(String baseUrl, String deviceToken, String jobId,
                                      boolean success, JSONObject result, String error) throws Exception {
        JSONObject body = new JSONObject();
        body.put("job_id", jobId);
        body.put("status", success ? "completed" : "failed");
        body.put("result", result == null ? JSONObject.NULL : result);
        body.put("error", error == null ? "" : error);
        if (body.toString().getBytes(StandardCharsets.UTF_8).length > 220000) {
            throw new IllegalArgumentException("Result is too large for the signal bridge. Use a narrower inspection.");
        }
        return request("POST", endpoint(baseUrl, "/api/device/result"), deviceToken, null, body);
    }

    private static JSONObject get(String url, String deviceToken) throws Exception {
        Request request = requestBuilder(url, deviceToken, null).get().build();
        try (Response response = HTTP.newCall(request).execute()) {
            rememberProtocol(response);
            String content = readBody(response);
            if (!response.isSuccessful()) throw serverError(response.code(), content);
            return content.isEmpty() ? new JSONObject() : new JSONObject(content);
        }
    }

    private static JSONObject request(String method, String url, String deviceToken,
                                      String setupCode, JSONObject body) throws Exception {
        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        RequestBody requestBody = RequestBody.create(payload, JSON_TYPE);
        Request.Builder builder = requestBuilder(url, deviceToken, setupCode);
        builder.method(method, requestBody);
        try (Response response = HTTP.newCall(builder.build()).execute()) {
            rememberProtocol(response);
            String content = readBody(response);
            if (!response.isSuccessful()) throw serverError(response.code(), content);
            return content.isEmpty() ? new JSONObject() : new JSONObject(content);
        }
    }

    private static Request.Builder requestBuilder(String url, String deviceToken, String setupCode) {
        Request.Builder builder = new Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-store")
                .header("User-Agent", "AgentDroid/0.3.5 Android");
        if (deviceToken != null && !deviceToken.isEmpty()) {
            builder.header("Authorization", "Bearer " + deviceToken);
        }
        if (setupCode != null && !setupCode.isEmpty()) {
            builder.header("X-Setup-Code", setupCode);
        }
        return builder;
    }

    private static void rememberProtocol(Response response) {
        Protocol protocol = response.protocol();
        lastProtocol = protocol == null ? "Unknown" : protocol.toString();
    }

    private static IOException serverError(int status, String content) {
        String detail = content == null ? "" : content.trim();
        if (detail.length() > 800) detail = detail.substring(0, 800) + "…";
        return new IOException("Signal server returned HTTP " + status
                + (detail.isEmpty() ? "." : ": " + detail));
    }

    private static String endpoint(String baseUrl, String path) {
        String base = normalizeBaseUrl(baseUrl);
        if (base == null) throw new IllegalArgumentException("Signal server URL must be a valid HTTPS address.");
        return base + path;
    }

    public static String normalizeBaseUrl(String value) {
        if (value == null) return null;
        String base = stripTrailingSlashes(value.trim());
        if (base.isEmpty() || base.length() > 2048) return null;
        try {
            java.net.URI uri = new java.net.URI(base);
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !isDnsHostname(host)
                    || !isCloudflareWorkersHostname(host)
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                    || (uri.getPath() != null && !uri.getPath().isEmpty() && !"/".equals(uri.getPath()))) return null;
            return stripTrailingSlashes(uri.toASCIIString());
        } catch (Exception e) {
            return null;
        }
    }

    private static String stripTrailingSlashes(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') end--;
        return end == value.length() ? value : value.substring(0, end);
    }

    private static boolean isCloudflareWorkersHostname(String host) {
        if (host == null) return false;
        String[] labels = host.toLowerCase(java.util.Locale.ROOT).split("\\.", -1);
        return labels.length == 4
                && isDnsLabel(labels[0])
                && isDnsLabel(labels[1])
                && "workers".equals(labels[2])
                && "dev".equals(labels[3]);
    }

    private static boolean isDnsLabel(String label) {
        return label != null && label.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?");
    }

    private static boolean isDnsHostname(String host) {
        if (host == null || host.length() < 4 || host.length() > 253 || host.indexOf('.') < 1) return false;
        int labelStart = 0;
        for (int i = 0; i <= host.length(); i++) {
            if (i == host.length() || host.charAt(i) == '.') {
                int length = i - labelStart;
                if (length < 1 || length > 63 || host.charAt(labelStart) == '-'
                        || host.charAt(i - 1) == '-') return false;
                if (i == host.length() && length < 2) return false;
                labelStart = i + 1;
                continue;
            }
            char ch = host.charAt(i);
            if (!((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '-')) return false;
        }
        return true;
    }

    private static String readBody(Response response) throws Exception {
        ResponseBody body = response.body();
        if (body == null) return "";
        try (InputStream input = body.byteStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > MAX_RESPONSE_BYTES) {
                    throw new IllegalStateException("Signal response exceeds the 300 KB client limit.");
                }
                output.write(buffer, 0, count);
            }
            return output.toString("UTF-8");
        }
    }
}

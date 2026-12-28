package studio.topt.agentdroid.bridge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public final class SignalBridgeClient {
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 12000;
    private static final int MAX_RESPONSE_BYTES = 300000;

    private SignalBridgeClient() { }

    public static JSONObject pair(String baseUrl, String setupCode, String controlCode, String deviceToken) throws Exception {
        JSONObject body = new JSONObject();
        body.put("control_code", controlCode);
        body.put("device_token", deviceToken);
        return request("POST", endpoint(baseUrl, "/api/pair"), null, setupCode, body);
    }

    public static JSONObject poll(String baseUrl, String deviceToken) throws Exception {
        HttpURLConnection connection = open(endpoint(baseUrl, "/api/device/next"), "GET", deviceToken, null);
        try {
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_NO_CONTENT) return null;
            String content = readBody(connection, status);
            if (status < 200 || status >= 300) throw new IllegalStateException("Signal server returned HTTP " + status + ": " + content);
            return new JSONObject(content);
        } finally {
            connection.disconnect();
        }
    }

    public static JSONArray pendingApprovals(String baseUrl, String deviceToken) throws Exception {
        JSONObject response = get(endpoint(baseUrl, "/api/device/approvals"), deviceToken);
        return response.optJSONArray("requests") == null ? new JSONArray() : response.optJSONArray("requests");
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

    private static JSONObject get(String endpoint, String deviceToken) throws Exception {
        HttpURLConnection connection = open(endpoint, "GET", deviceToken, null);
        try {
            int status = connection.getResponseCode();
            String content = readBody(connection, status);
            if (status < 200 || status >= 300) throw new IllegalStateException("Signal server returned HTTP " + status + ": " + content);
            return new JSONObject(content);
        } finally {
            connection.disconnect();
        }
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

    public static String normalizeBaseUrl(String value) {
        if (value == null) return null;
        String base = value.trim().replaceAll("/+$", "");
        try {
            URL url = new URL(base);
            if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getHost().isEmpty()
                    || url.getUserInfo() != null || url.getQuery() != null || url.getRef() != null
                    || (url.getPath() != null && !url.getPath().isEmpty() && !"/".equals(url.getPath()))) return null;
            return base;
        } catch (Exception e) {
            return null;
        }
    }

    private static JSONObject request(String method, String endpoint, String deviceToken,
                                      String setupCode, JSONObject body) throws Exception {
        HttpURLConnection connection = open(endpoint, method, deviceToken, setupCode);
        try {
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setFixedLengthStreamingMode(payload.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(payload);
            }
            int status = connection.getResponseCode();
            String content = readBody(connection, status);
            if (status < 200 || status >= 300) throw new IllegalStateException("Signal server returned HTTP " + status + ": " + content);
            return content.isEmpty() ? new JSONObject() : new JSONObject(content);
        } finally {
            connection.disconnect();
        }
    }

    private static HttpURLConnection open(String endpoint, String method, String deviceToken, String setupCode) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("Cache-Control", "no-store");
        if (deviceToken != null && !deviceToken.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + deviceToken);
        if (setupCode != null && !setupCode.isEmpty()) connection.setRequestProperty("X-Setup-Code", setupCode);
        return connection;
    }

    private static String endpoint(String baseUrl, String path) {
        String base = normalizeBaseUrl(baseUrl);
        if (base == null) throw new IllegalArgumentException("Signal server URL must be a valid HTTPS address.");
        return base + path;
    }

    private static String readBody(HttpURLConnection connection, int status) throws Exception {
        InputStream input = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        if (input == null) return "";
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > MAX_RESPONSE_BYTES) throw new IllegalStateException("Signal response exceeds the 300 KB client limit.");
                out.write(buffer, 0, count);
            }
            return out.toString("UTF-8");
        }
    }
}

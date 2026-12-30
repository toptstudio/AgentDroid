package studio.topt.agentdroid.bridge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import okhttp3.Dns;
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
    private static final String CLOUDFLARE_DOH_HOST = "cloudflare-dns.com";
    private static volatile String lastDnsResolver = "Not resolved";

    private static final Dns DOH_BOOTSTRAP_DNS = hostname -> {
        if (!CLOUDFLARE_DOH_HOST.equalsIgnoreCase(hostname)) {
            throw new UnknownHostException("Only the Cloudflare DNS-over-HTTPS endpoint is permitted by the bootstrap resolver.");
        }
        try {
            return Arrays.asList(
                    InetAddress.getByAddress(hostname, new byte[]{1, 1, 1, 1}),
                    InetAddress.getByAddress(hostname, new byte[]{1, 0, 0, 1}));
        } catch (UnknownHostException error) {
            throw new UnknownHostException("Could not initialize the Cloudflare DNS-over-HTTPS bootstrap addresses.");
        }
    };

    private static final OkHttpClient DNS_HTTP = new OkHttpClient.Builder()
            .dns(DOH_BOOTSTRAP_DNS)
            .protocols(Arrays.asList(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build();

    private static final Dns RESILIENT_DNS = hostname -> {
        try {
            List<InetAddress> addresses = Dns.SYSTEM.lookup(hostname);
            lastDnsResolver = "Android system DNS";
            return addresses;
        } catch (UnknownHostException systemError) {
            List<InetAddress> addresses = lookupCloudflareDoh(hostname, systemError);
            lastDnsResolver = "Cloudflare DNS over HTTPS";
            return addresses;
        }
    };

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .dns(RESILIENT_DNS)
            .protocols(Arrays.asList(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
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

    public static String getLastDnsResolverLabel() {
        return lastDnsResolver;
    }

    public static boolean isDnsResolutionFailure(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof UnknownHostException) return true;
            String message = current.getMessage();
            if (message == null) continue;
            String normalized = message.toLowerCase(java.util.Locale.ROOT);
            if (normalized.contains("eai_nodata")
                    || normalized.contains("no address associated with hostname")
                    || normalized.contains("unable to resolve host")
                    || normalized.contains("unknownhost")
                    || normalized.contains("dns-over-https")
                    || normalized.contains("no a or aaaa address")) {
                return true;
            }
        }
        return false;
    }

    private static List<InetAddress> lookupCloudflareDoh(String hostname,
                                                         UnknownHostException systemError) throws UnknownHostException {
        List<InetAddress> addresses = new ArrayList<InetAddress>();
        Set<String> seen = new HashSet<String>();
        StringBuilder diagnostics = new StringBuilder();

        for (String recordType : new String[]{"A", "AAAA"}) {
            String url = "https://" + CLOUDFLARE_DOH_HOST + "/dns-query?name=" + hostname
                    + "&type=" + recordType;
            Request request = new Request.Builder()
                    .url(url)
                    .header("Accept", "application/dns-json")
                    .header("Cache-Control", "no-cache")
                    .header("User-Agent", "AgentDroid/0.3.5 DNS fallback")
                    .get()
                    .build();

            try (Response response = DNS_HTTP.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    appendDnsDiagnostic(diagnostics, recordType + " HTTP " + response.code());
                    continue;
                }
                ResponseBody body = response.body();
                if (body == null) {
                    appendDnsDiagnostic(diagnostics, recordType + " empty response");
                    continue;
                }
                JSONObject answer = new JSONObject(body.string());
                int status = answer.optInt("Status", -1);
                if (status != 0) {
                    appendDnsDiagnostic(diagnostics, recordType + " DNS status " + status);
                    continue;
                }

                JSONArray records = answer.optJSONArray("Answer");
                if (records == null) continue;
                int wantedType = "A".equals(recordType) ? 1 : 28;
                for (int i = 0; i < records.length(); i++) {
                    JSONObject record = records.optJSONObject(i);
                    if (record == null || record.optInt("type", -1) != wantedType) continue;
                    String data = record.optString("data", "").trim();
                    if (data.isEmpty()) continue;
                    try {
                        InetAddress address = parseDnsAddress(hostname, data, wantedType);
                        if (seen.add(address.getHostAddress())) addresses.add(address);
                    } catch (Exception invalidAddress) {
                        appendDnsDiagnostic(diagnostics, recordType + " returned an invalid numeric address");
                    }
                }
            } catch (Exception resolverError) {
                appendDnsDiagnostic(diagnostics, recordType + " " + resolverError.getClass().getSimpleName());
            }
        }

        if (!addresses.isEmpty()) return addresses;
        String detail = diagnostics.length() == 0 ? "no A or AAAA records were returned" : diagnostics.toString();
        UnknownHostException combined = new UnknownHostException("Android system DNS could not resolve '"
                + hostname + "' and Cloudflare DNS-over-HTTPS returned no usable public A/AAAA address ("
                + detail + "). Check the Custom Domain record in the active Cloudflare zone.");
        combined.initCause(systemError);
        throw combined;
    }

    private static InetAddress parseDnsAddress(String hostname, String value,
                                                int recordType) throws Exception {
        if (recordType == 1) {
            String[] labels = value.split("\\.", -1);
            if (labels.length != 4) throw new IllegalArgumentException("Invalid IPv4 answer.");
            byte[] raw = new byte[4];
            for (int i = 0; i < labels.length; i++) {
                if (!labels[i].matches("[0-9]{1,3}")) {
                    throw new IllegalArgumentException("Invalid IPv4 answer.");
                }
                int octet = Integer.parseInt(labels[i]);
                if (octet > 255) throw new IllegalArgumentException("Invalid IPv4 answer.");
                raw[i] = (byte) octet;
            }
            return InetAddress.getByAddress(hostname, raw);
        }
        if (recordType == 28 && value.indexOf(':') >= 0
                && value.matches("(?i)[0-9a-f:.]+")) {
            InetAddress parsed = InetAddress.getByName(value);
            byte[] raw = parsed.getAddress();
            if (raw.length == 16) return InetAddress.getByAddress(hostname, raw);
        }
        throw new IllegalArgumentException("Invalid DNS answer type or address.");
    }

    private static void appendDnsDiagnostic(StringBuilder target, String detail) {
        if (target.length() > 0) target.append("; ");
        if (target.length() < 160) {
            target.append(detail);
            if (target.length() > 160) target.setLength(160);
        }
    }

    public static JSONObject checkHealth(String baseUrl) throws Exception {
        Request request = requestBuilder(endpoint(baseUrl, "/api/health"), null, null)
                .get()
                .build();
        try (Response response = newCall(request).execute()) {
            rememberProtocol(response);
            String content = readBody(response);
            if (!response.isSuccessful()) throw serverError(response.code(), content);
            JSONObject result = content.isEmpty() ? new JSONObject() : new JSONObject(content);
            result.put("http_status", response.code());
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
        try (Response response = newCall(request).execute()) {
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
        try (Response response = newCall(request).execute()) {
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
        try (Response response = newCall(builder.build()).execute()) {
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

    private static okhttp3.Call newCall(Request request) {
        // Cloudflare rotates public edge certificates and their issuing CAs.
        // Use Android's normal PKI chain and hostname verification for Worker
        // custom domains; do not pin a public Cloudflare edge CA key here.
        return HTTP.newCall(request);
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

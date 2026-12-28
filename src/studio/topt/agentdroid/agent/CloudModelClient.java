package studio.topt.agentdroid.agent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class CloudModelClient {
    public interface Callback {
        void onSuccess(String content);
        void onFailure(String message);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private CloudModelClient() { }

    public static void complete(final String baseUrl, final String model, final String apiKey,
                                final String systemPrompt, final String userPrompt, final Callback callback) {
        EXECUTOR.execute(new Runnable() {
            @Override public void run() {
                HttpURLConnection connection = null;
                try {
                    String endpoint = baseUrl.trim().replaceAll("/+$", "");
                    if (!endpoint.endsWith("/chat/completions")) endpoint += "/chat/completions";
                    URL url = new URL(endpoint);
                    String host = url.getHost();
                    boolean https = "https".equalsIgnoreCase(url.getProtocol());
                    boolean loopbackHttp = "http".equalsIgnoreCase(url.getProtocol()) && host != null
                            && ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "::1".equals(host))
                            && (apiKey == null || apiKey.trim().isEmpty());
                    if (host == null || !(https || loopbackHttp) || url.getUserInfo() != null) {
                        throw new IllegalArgumentException("Remote model endpoints must use HTTPS. HTTP is allowed only for localhost without an API key.");
                    }
                    JSONObject payload = new JSONObject();
                    payload.put("model", model);
                    payload.put("temperature", 0.15);
                    JSONArray messages = new JSONArray();
                    messages.put(new JSONObject().put("role", "system").put("content", systemPrompt));
                    messages.put(new JSONObject().put("role", "user").put("content", userPrompt));
                    payload.put("messages", messages);

                    connection = (HttpURLConnection) url.openConnection();
                    connection.setRequestMethod("POST");
                    connection.setInstanceFollowRedirects(false);
                    connection.setConnectTimeout(18000);
                    connection.setReadTimeout(35000);
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    connection.setRequestProperty("Accept", "application/json");
                    if (apiKey != null && !apiKey.trim().isEmpty()) {
                        connection.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
                    }
                    byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
                    connection.setFixedLengthStreamingMode(body.length);
                    try (OutputStream output = connection.getOutputStream()) {
                        output.write(body);
                        output.flush();
                    }

                    int status = connection.getResponseCode();
                    InputStream stream = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
                    String response = readAll(stream);
                    if (status < 200 || status >= 300) {
                        String reason = response.length() > 700 ? response.substring(0, 700) : response;
                        throw new IllegalStateException("Model endpoint returned HTTP " + status + ": " + reason);
                    }
                    JSONObject root = new JSONObject(response);
                    JSONArray choices = root.optJSONArray("choices");
                    if (choices == null || choices.length() == 0) throw new IllegalStateException("The model returned no choices.");
                    JSONObject message = choices.getJSONObject(0).optJSONObject("message");
                    if (message == null) throw new IllegalStateException("The model response did not contain a message.");
                    String content = message.optString("content", "");
                    if (content.trim().isEmpty()) throw new IllegalStateException("The model returned an empty response.");
                    callback.onSuccess(content);
                } catch (Exception e) {
                    callback.onFailure(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        });
    }

    private static String readAll(InputStream stream) throws Exception {
        if (stream == null) return "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                out.append(line);
                if (out.length() > 2000000) throw new IllegalStateException("The model response was too large.");
            }
            return out.toString();
        }
    }
}

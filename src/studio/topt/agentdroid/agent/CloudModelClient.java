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
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class CloudModelClient {
    public interface Callback {
        void onSuccess(String content);
        void onFailure(String message);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final int MAX_RESPONSE_CHARS = 512000;

    private CloudModelClient() { }

    public static void complete(final String baseUrl, final String model, final String apiKey,
                                final String systemPrompt, final String userPrompt, final Callback callback) {
        EXECUTOR.execute(new Runnable() {
            @Override public void run() {
                HttpURLConnection connection = null;
                try {
                    String endpoint = stripTrailingSlashes(baseUrl.trim());
                    URL base = new URL(endpoint);
                    String host = base.getHost();
                    boolean https = "https".equalsIgnoreCase(base.getProtocol());
                    boolean loopbackHttp = "http".equalsIgnoreCase(base.getProtocol()) && host != null
                            && ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "::1".equals(host))
                            && (apiKey == null || apiKey.trim().isEmpty());
                    if (host == null || !(https || loopbackHttp) || base.getUserInfo() != null) {
                        throw new IllegalArgumentException("Remote model endpoints must use HTTPS. HTTP is allowed only for localhost without an API key.");
                    }

                    boolean openAiResponses = "api.openai.com".equalsIgnoreCase(host);
                    if (openAiResponses) {
                        endpoint = stripEndpointSuffix(endpoint);
                        endpoint += "/responses";
                    } else if (!endpoint.endsWith("/chat/completions")) {
                        endpoint += "/chat/completions";
                    }

                    JSONObject payload = openAiResponses
                            ? createResponsesPayload(model, systemPrompt, userPrompt)
                            : createChatCompletionsPayload(model, systemPrompt, userPrompt);

                    connection = (HttpURLConnection) new URL(endpoint).openConnection();
                    connection.setRequestMethod("POST");
                    connection.setInstanceFollowRedirects(false);
                    connection.setConnectTimeout(18000);
                    connection.setReadTimeout(45000);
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
                    String content = openAiResponses
                            ? extractResponsesOutput(root)
                            : extractChatCompletionsOutput(root);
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

    private static String stripTrailingSlashes(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') end--;
        return end == value.length() ? value : value.substring(0, end);
    }

    private static String stripEndpointSuffix(String endpoint) {
        if (endpoint.endsWith("/chat/completions")) {
            return endpoint.substring(0, endpoint.length() - "/chat/completions".length());
        }
        if (endpoint.endsWith("/responses")) {
            return endpoint.substring(0, endpoint.length() - "/responses".length());
        }
        return endpoint;
    }

    private static JSONObject createChatCompletionsPayload(String model, String systemPrompt, String userPrompt) throws Exception {
        JSONObject payload = new JSONObject();
        payload.put("model", model);
        payload.put("temperature", 0.15);
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", systemPrompt));
        messages.put(new JSONObject().put("role", "user").put("content", userPrompt));
        payload.put("messages", messages);
        return payload;
    }

    private static JSONObject createResponsesPayload(String model, String systemPrompt, String userPrompt) throws Exception {
        JSONObject payload = new JSONObject();
        payload.put("model", model);
        payload.put("instructions", systemPrompt);
        payload.put("input", userPrompt);
        payload.put("store", false);

        JSONArray tools = new JSONArray();
        tools.put(new JSONObject()
                .put("type", "web_search")
                .put("search_context_size", "medium"));
        tools.put(createBrowserActionTool());

        payload.put("tools", tools);
        payload.put("tool_choice", "auto");
        payload.put("parallel_tool_calls", false);
        payload.put("max_tool_calls", 2);
        payload.put("max_output_tokens", 2400);
        return payload;
    }

    private static JSONObject createBrowserActionTool() throws Exception {
        JSONArray actions = new JSONArray();
        for (String action : new String[]{"navigate", "back", "forward", "reload", "scroll_down", "scroll_up",
                "click", "type", "find_text", "inspect", "crawl_site", "done", "ask_user"}) {
            actions.put(action);
        }

        JSONObject properties = new JSONObject();
        properties.put("action", new JSONObject()
                .put("type", "string")
                .put("enum", actions)
                .put("description", "Choose exactly one supported browser action. Prefer read-only inspection; use ask_user for approvals, consequential decisions or missing user input."));
        properties.put("message", nullableSchema("string", "Brief user-facing progress, completion or clarification message. Do not claim an action succeeded unless Android confirms it."));
        properties.put("url", nullableSchema("string", "HTTP or HTTPS destination for navigate. Never include credentials, tokens or private network addresses."));
        properties.put("selector", nullableSchema("string", "CSS selector for a visible element actually present in the latest page snapshot. Do not invent selectors or target hidden controls."));
        properties.put("text", nullableSchema("string", "Text for find_text or type. Never provide passwords, payment data, one-time codes, API keys or other credentials."));
        properties.put("amount", nullableSchema("integer", "Scroll distance in CSS pixels for scroll_up or scroll_down; Android clamps the value to a safe range."));

        JSONArray required = new JSONArray();
        required.put("action").put("message").put("url").put("selector").put("text").put("amount");

        JSONObject parameters = new JSONObject();
        parameters.put("type", "object");
        parameters.put("properties", properties);
        parameters.put("required", required);
        parameters.put("additionalProperties", false);

        JSONObject tool = new JSONObject();
        tool.put("type", "function");
        tool.put("name", "browser_action");
        tool.put("description", "Request one guarded action from the AgentDroid browser. Use read-only inspection first. Never submit forms, enter credentials or perform consequential actions.");
        tool.put("parameters", parameters);
        tool.put("strict", true);
        return tool;
    }

    private static JSONObject nullableSchema(String type, String description) throws Exception {
        JSONArray types = new JSONArray();
        types.put(type).put("null");
        return new JSONObject().put("type", types).put("description", description);
    }

    private static String extractChatCompletionsOutput(JSONObject root) throws Exception {
        JSONArray choices = root.optJSONArray("choices");
        if (choices == null || choices.length() == 0) throw new IllegalStateException("The model returned no choices.");
        JSONObject message = choices.getJSONObject(0).optJSONObject("message");
        if (message == null) throw new IllegalStateException("The model response did not contain a message.");
        String content = message.optString("content", "");
        if (content.trim().isEmpty()) throw new IllegalStateException("The model returned an empty message.");
        return content;
    }

    private static String extractResponsesOutput(JSONObject root) throws Exception {
        String status = root.optString("status", "completed");
        if ("incomplete".equals(status)) {
            JSONObject details = root.optJSONObject("incomplete_details");
            String reason = details == null ? "unknown reason" : details.optString("reason", "unknown reason");
            throw new IllegalStateException("The model response was incomplete (" + reason + "). Reduce the task scope and retry.");
        }
        if ("failed".equals(status)) {
            JSONObject error = root.optJSONObject("error");
            String message = error == null ? "The Responses API request failed." : error.optString("message", "The Responses API request failed.");
            throw new IllegalStateException(message);
        }

        JSONArray output = root.optJSONArray("output");
        if (output == null) throw new IllegalStateException("The Responses API returned no output items.");

        for (int i = 0; i < output.length(); i++) {
            JSONObject item = output.optJSONObject(i);
            if (item == null || !"function_call".equals(item.optString("type"))) continue;
            if (!"browser_action".equals(item.optString("name"))) {
                throw new IllegalStateException("The model requested an unsupported function.");
            }
            String arguments = item.optString("arguments", "");
            JSONObject action = new JSONObject(arguments);
            if (!action.has("action")) throw new IllegalStateException("The browser action did not include an action name.");
            return action.toString();
        }

        StringBuilder text = new StringBuilder();
        ArrayList<String> sources = new ArrayList<String>();
        String directText = root.optString("output_text", "");
        if (!directText.isEmpty()) text.append(directText);

        for (int i = 0; i < output.length(); i++) {
            JSONObject item = output.optJSONObject(i);
            if (item == null || !"message".equals(item.optString("type"))) continue;
            JSONArray parts = item.optJSONArray("content");
            if (parts == null) continue;
            for (int p = 0; p < parts.length(); p++) {
                JSONObject part = parts.optJSONObject(p);
                if (part == null) continue;
                if ("refusal".equals(part.optString("type"))) {
                    throw new IllegalStateException("The model declined this request: " + part.optString("refusal", "request refused"));
                }
                if (!"output_text".equals(part.optString("type"))) continue;
                String partText = part.optString("text", "");
                if (!partText.isEmpty() && text.indexOf(partText) < 0) {
                    if (text.length() > 0) text.append("\n");
                    text.append(partText);
                }
                JSONArray annotations = part.optJSONArray("annotations");
                if (annotations == null) continue;
                for (int a = 0; a < annotations.length(); a++) {
                    JSONObject annotation = annotations.optJSONObject(a);
                    if (annotation == null || !"url_citation".equals(annotation.optString("type"))) continue;
                    String url = annotation.optString("url", "");
                    String title = annotation.optString("title", url);
                    if (!url.isEmpty()) {
                        String source = "- [" + title + "](" + url + ")";
                        if (!sources.contains(source) && sources.size() < 8) sources.add(source);
                    }
                }
            }
        }

        String answer = text.toString().trim();
        if (answer.isEmpty()) throw new IllegalStateException("The model returned neither a browser action nor a final answer.");
        try {
            JSONObject suppliedAction = new JSONObject(answer);
            if (suppliedAction.has("action")) return suppliedAction.toString();
        } catch (Exception ignored) { }

        if (!sources.isEmpty()) {
            answer += "\n\nSources:\n" + joinLines(sources);
        }
        JSONObject done = new JSONObject();
        done.put("action", "done");
        done.put("message", answer);
        return done.toString();
    }

    private static String joinLines(ArrayList<String> lines) {
        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            if (out.length() > 0) out.append('\n');
            out.append(line);
        }
        return out.toString();
    }

    private static String readAll(InputStream stream) throws Exception {
        if (stream == null) return "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                out.append(line);
                if (out.length() > MAX_RESPONSE_CHARS) throw new IllegalStateException("The model response was too large.");
            }
            return out.toString();
        }
    }
}

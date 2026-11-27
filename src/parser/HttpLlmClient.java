package parser;

import exception.ServiceUnavailableException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stand-in for the instructor-supplied LlmClient. Reads LLM_API_KEY (and
 * optionally LLM_PROVIDER = anthropic | openai | gemini, LLM_MODEL) from the
 * environment. If the key is missing it throws ServiceUnavailableException (503)
 * instead of crashing. Uses only java.net.http from the JDK.
 */
public class HttpLlmClient implements LlmClient {
    private final String apiKey;
    private final String provider;
    private final String model;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public HttpLlmClient() {
        this(System.getenv("LLM_API_KEY"));
    }

    public HttpLlmClient(String apiKey) {
        this.apiKey = apiKey;
        String p = System.getenv("LLM_PROVIDER");
        this.provider = (p == null || p.isBlank()) ? "anthropic" : p.trim().toLowerCase();
        String m = System.getenv("LLM_MODEL");
        this.model = (m == null || m.isBlank()) ? defaultModel(provider) : m.trim();
    }

    private static String defaultModel(String provider) {
        switch (provider) {
            case "openai": return "gpt-4o-mini";
            case "gemini": return "gemini-2.0-flash";
            default: return "claude-sonnet-4-5";
        }
    }

    /** True when LLM_API_KEY is set to something non-blank. */
    public static boolean isKeyPresent() {
        String key = System.getenv("LLM_API_KEY");
        return key != null && !key.isBlank();
    }

    private static final int MAX_ATTEMPTS = 3;

    /**
     * Sends the prompt. Temporary problems (HTTP 429 / 500 / 502 / 503 / 504, network errors,
     * timeouts) are retried up to 3 times with a short pause. Other errors (e.g. 400, 401, 403,
     * 404) fail immediately. The provider's own error message is included to help debugging
     * (the API key is never printed).
     */
    @Override
    public String complete(String prompt) throws IOException {
        if (apiKey == null || apiKey.isBlank()) {
            throw new ServiceUnavailableException("LLM_API_KEY is not set; AI features are unavailable");
        }
        HttpRequest request = buildRequest(prompt);
        IOException last = new IOException("LLM call failed");

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            int status;
            String responseBody;
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                status = response.statusCode();
                responseBody = response.body();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("LLM call interrupted", e);
            } catch (IOException e) { // network error or timeout: worth retrying
                last = e;
                pauseBeforeRetry(attempt);
                continue;
            }

            if (status == 200) {
                try {
                    return extractText(responseBody);
                } catch (IllegalArgumentException | ClassCastException | IndexOutOfBoundsException e) {
                    throw new IOException("Unexpected LLM response format", e);
                }
            }
            last = new IOException("LLM provider returned HTTP " + status + describe(responseBody));
            if (!isRetryable(status)) {
                throw last;
            }
            pauseBeforeRetry(attempt);
        }
        throw last;
    }

    private static boolean isRetryable(int status) {
        return status == 429 || status == 500 || status == 502 || status == 503 || status == 504;
    }

    private static void pauseBeforeRetry(int attempt) throws IOException {
        if (attempt >= MAX_ATTEMPTS) {
            return;
        }
        try {
            Thread.sleep(1500L * attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("LLM call interrupted", e);
        }
    }

    /** Pulls the provider's error message out of the response body (or a short raw excerpt). */
    @SuppressWarnings("unchecked")
    private static String describe(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        String text = null;
        try {
            Object error = SimpleJson.parseObject(body).get("error");
            if (error instanceof Map) {
                Object message = ((Map<String, Object>) error).get("message");
                if (message instanceof String) {
                    text = (String) message;
                }
            } else if (error instanceof String) {
                text = (String) error;
            }
        } catch (IllegalArgumentException e) {
            // not JSON: fall through to the raw excerpt
        }
        if (text == null) {
            text = body;
        }
        text = text.replaceAll("\\s+", " ").trim();
        if (text.length() > 200) {
            text = text.substring(0, 200) + "...";
        }
        return ": " + text;
    }

    private HttpRequest buildRequest(String prompt) {
        HttpRequest.Builder b = HttpRequest.newBuilder().timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json");
        Map<String, Object> body = new LinkedHashMap<>();
        switch (provider) {
            case "openai": {
                body.put("model", model);
                body.put("messages", list(message("user", prompt)));
                return b.uri(URI.create("https://api.openai.com/v1/chat/completions"))
                        .header("Authorization", "Bearer " + apiKey)
                        .POST(HttpRequest.BodyPublishers.ofString(SimpleJson.toJson(body))).build();
            }
            case "gemini": {
                Map<String, Object> part = new LinkedHashMap<>();
                part.put("text", prompt);
                Map<String, Object> content = new LinkedHashMap<>();
                content.put("parts", list(part));
                body.put("contents", list(content));
                return b.uri(URI.create("https://generativelanguage.googleapis.com/v1beta/models/"
                                + model + ":generateContent"))
                        .header("x-goog-api-key", apiKey)
                        .POST(HttpRequest.BodyPublishers.ofString(SimpleJson.toJson(body))).build();
            }
            default: {
                body.put("model", model);
                body.put("max_tokens", 1024);
                body.put("messages", list(message("user", prompt)));
                return b.uri(URI.create("https://api.anthropic.com/v1/messages"))
                        .header("x-api-key", apiKey)
                        .header("anthropic-version", "2023-06-01")
                        .POST(HttpRequest.BodyPublishers.ofString(SimpleJson.toJson(body))).build();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private String extractText(String responseBody) {
        Map<String, Object> root = SimpleJson.parseObject(responseBody);
        switch (provider) {
            case "openai": {
                Map<String, Object> first = (Map<String, Object>) ((List<Object>) root.get("choices")).get(0);
                return (String) ((Map<String, Object>) first.get("message")).get("content");
            }
            case "gemini": {
                Map<String, Object> first = (Map<String, Object>) ((List<Object>) root.get("candidates")).get(0);
                Map<String, Object> content = (Map<String, Object>) first.get("content");
                return (String) ((Map<String, Object>) ((List<Object>) content.get("parts")).get(0)).get("text");
            }
            default: {
                Map<String, Object> first = (Map<String, Object>) ((List<Object>) root.get("content")).get(0);
                return (String) first.get("text");
            }
        }
    }

    private static Map<String, Object> message(String role, String content) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("content", content);
        return m;
    }

    private static List<Object> list(Object item) {
        List<Object> l = new ArrayList<>();
        l.add(item);
        return l;
    }
}
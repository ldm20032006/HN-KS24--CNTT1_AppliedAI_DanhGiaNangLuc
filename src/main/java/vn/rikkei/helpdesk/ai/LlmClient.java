package vn.rikkei.helpdesk.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.rikkei.helpdesk.common.BusinessException;

/** Chỉ phụ trách gọi HTTP đến API Chat Completions kiểu OpenAI. */
@Component
public class LlmClient {

    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);
    private static final String AI_UNAVAILABLE_MESSAGE = "Dịch vụ AI tạm thời không phản hồi";

    private final ObjectMapper objectMapper;
    private final String endpoint;
    private final String apiKey;
    private final String model;
    private final long timeoutSeconds;
    private final HttpClient httpClient;

    public LlmClient(ObjectMapper objectMapper,
                     @Value("${llm.base-url}") String baseUrl,
                     @Value("${llm.api-key}") String apiKey,
                     @Value("${llm.model}") String model,
                     @Value("${llm.timeout-seconds}") long timeoutSeconds) {
        this.objectMapper = objectMapper;
        this.endpoint = buildEndpoint(baseUrl);
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model;
        this.timeoutSeconds = timeoutSeconds > 0 ? timeoutSeconds : 20L;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(this.timeoutSeconds))
                .build();
    }

    public String getModel() {
        return model;
    }

    public String chatCompletion(String systemPrompt, String userPrompt) {
        return chatCompletion(systemPrompt, userPrompt, true);
    }

    String chatCompletion(String systemPrompt, String userPrompt, boolean allow429Retry) {
        HttpRequest request = buildRequest(systemPrompt, userPrompt);
        HttpResponse<String> response = executeOnce(request);

        int statusCode = response.statusCode();
        if (statusCode == 429 && allow429Retry) {
            long waitSeconds = parseRetryAfterSeconds(response);
            log.warn("LLM returned HTTP 429; waiting {}s before single retry", waitSeconds);
            sleepSeconds(waitSeconds);
            response = executeOnce(request);
            statusCode = response.statusCode();
        }

        if (statusCode < 200 || statusCode >= 300) {
            log.warn("LLM returned non-2xx HTTP status: {}", statusCode);
            throw unavailable();
        }

        return extractContent(response.body());
    }

    private HttpResponse<String> executeOnce(HttpRequest request) {
        CompletableFuture<HttpResponse<String>> future =
                httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            log.warn("LLM request timed out after {}s", timeoutSeconds);
            throw unavailable();
        } catch (InterruptedException ex) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            log.warn("LLM request was interrupted");
            throw unavailable();
        } catch (ExecutionException ex) {
            future.cancel(true);
            Throwable cause = ex.getCause();
            log.warn("LLM request failed ({})", cause != null ? cause.getClass().getSimpleName() : "ExecutionException");
            throw unavailable();
        } catch (RuntimeException ex) {
            future.cancel(true);
            log.warn("LLM request failed ({})", ex.getClass().getSimpleName());
            throw unavailable();
        }
    }

    static long parseRetryAfterSeconds(HttpResponse<?> response) {
        String header = response.headers().firstValue("Retry-After").orElse(null);
        if (header == null || header.isBlank()) {
            return 1L;
        }
        try {
            long seconds = Long.parseLong(header.trim());
            if (seconds < 0) {
                return 1L;
            }
            return Math.min(seconds, 3L);
        } catch (NumberFormatException ex) {
            return 1L;
        }
    }

    private static void sleepSeconds(long seconds) {
        if (seconds <= 0) {
            return;
        }
        try {
            TimeUnit.SECONDS.sleep(seconds);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Interrupted while waiting for Retry-After");
            throw unavailable();
        }
    }

    private HttpRequest buildRequest(String systemPrompt, String userPrompt) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", model);
            payload.put("temperature", 0.2);
            payload.put("response_format", Map.of("type", "json_object"));
            payload.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt),
                    Map.of("role", "user", "content", userPrompt)));

            String bodyJson = objectMapper.writeValueAsString(payload);
            return HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8))
                    .build();
        } catch (Exception ex) {
            log.warn("Failed to build LLM HTTP request ({})", ex.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private String extractContent(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            throw new BadAiOutputException("Phản hồi LLM rỗng");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(responseBody);
        } catch (JsonProcessingException ex) {
            throw new BadAiOutputException("Phản hồi HTTP từ LLM không phải JSON hợp lệ");
        }
        JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
        if (!contentNode.isTextual() || contentNode.asText().isBlank()) {
            throw new BadAiOutputException("Thiếu hoặc rỗng choices[0].message.content");
        }
        return contentNode.asText();
    }

    private static String buildEndpoint(String baseUrl) {
        String clean = baseUrl == null ? "" : baseUrl.trim();
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        return clean + "/chat/completions";
    }

    private static BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", AI_UNAVAILABLE_MESSAGE);
    }
}
